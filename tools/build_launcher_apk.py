import os
import shutil
import subprocess
import sys
import tempfile
import zipfile


def find_sdk_dir():
    for env_key in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        val = os.environ.get(env_key)
        if val and os.path.isdir(val):
            return val
    default_dir = os.path.expanduser(r'~\AppData\Local\Android\Sdk')
    if os.path.isdir(default_dir):
        return default_dir
    raise FileNotFoundError(
        'Android SDK not found. Set ANDROID_HOME or install SDK at ' + default_dir
    )


def find_build_tools(sdk_dir):
    preferred = os.path.join(sdk_dir, 'build-tools', '36.0.0')
    if os.path.isdir(preferred):
        return preferred
    bt_root = os.path.join(sdk_dir, 'build-tools')
    if os.path.isdir(bt_root):
        versions = sorted(
            [d for d in os.listdir(bt_root) if os.path.isdir(os.path.join(bt_root, d))],
            reverse=True,
        )
        if versions:
            return os.path.join(bt_root, versions[0])
    raise FileNotFoundError('No Android build-tools found under ' + bt_root)


def find_jdk_tool(tool_name):
    exe_name = tool_name + ('.exe' if os.name == 'nt' else '')
    java_home = os.environ.get('JAVA_HOME')
    if java_home:
        candidate = os.path.join(java_home, 'bin', exe_name)
        if os.path.isfile(candidate):
            return candidate, java_home
    found = shutil.which(tool_name)
    if found:
        bin_dir = os.path.dirname(os.path.abspath(found))
        inferred_home = os.path.dirname(bin_dir)
        return found, inferred_home
    raise FileNotFoundError(
        f'Could not locate {tool_name}. Ensure JAVA_HOME is set or {tool_name} is on PATH.'
    )


def get_ascii_temp_dir(name):
    base = tempfile.gettempdir()
    try:
        base.encode('ascii')
        return os.path.join(base, name)
    except UnicodeEncodeError:
        drive = os.environ.get('SystemDrive', 'C:')
        return os.path.join(drive + os.sep, 'Temp', name)


def build_launcher_apk():
    print('=' * 64)
    print('  Building NextGen Geek Launcher APK (com.nextgen.launcher)')
    print('=' * 64)

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    repo_root = os.path.dirname(tools_dir)
    src_proj = os.path.join(tools_dir, 'launcher_project')
    if not os.path.isdir(src_proj):
        raise FileNotFoundError('Project directory missing: ' + src_proj)

    sdk_dir = find_sdk_dir()
    build_tools = find_build_tools(sdk_dir)
    android_jar = os.path.join(sdk_dir, 'platforms', 'android-34', 'android.jar')
    if not os.path.isfile(android_jar):
        raise FileNotFoundError('android.jar not found: ' + android_jar)

    javac, java_home = find_jdk_tool('javac')
    keytool, _ = find_jdk_tool('keytool')

    aapt2 = os.path.join(build_tools, 'aapt2.exe' if os.name == 'nt' else 'aapt2')
    d8 = os.path.join(build_tools, 'd8.bat' if os.name == 'nt' else 'd8')
    zipalign = os.path.join(build_tools, 'zipalign.exe' if os.name == 'nt' else 'zipalign')
    apksigner = os.path.join(build_tools, 'apksigner.bat' if os.name == 'nt' else 'apksigner')
    debug_ks = os.path.expanduser(os.path.join('~', '.android', 'debug.keystore'))

    env = os.environ.copy()
    if java_home and os.path.isdir(java_home):
        env['JAVA_HOME'] = java_home
        java_bin = os.path.join(java_home, 'bin')
        env['PATH'] = java_bin + os.pathsep + env.get('PATH', '')

    print(f'[*] SDK       : {sdk_dir}')
    print(f'[*] BuildTools: {build_tools}')
    print(f'[*] javac     : {javac}')

    temp_proj = get_ascii_temp_dir('nextgen_launcher_build')
    if os.path.exists(temp_proj):
        shutil.rmtree(temp_proj)
    os.makedirs(os.path.dirname(temp_proj), exist_ok=True)
    shutil.copytree(src_proj, temp_proj)

    bin_dir = os.path.join(temp_proj, 'bin')
    dex_dir = os.path.join(temp_proj, 'dex')
    gen_dir = os.path.join(temp_proj, 'gen')
    os.makedirs(bin_dir, exist_ok=True)
    os.makedirs(dex_dir, exist_ok=True)
    os.makedirs(gen_dir, exist_ok=True)

    res_dir = os.path.join(temp_proj, 'res')
    src_dir = os.path.join(temp_proj, 'src')
    manifest = os.path.join(temp_proj, 'AndroidManifest.xml')
    compiled_res = os.path.join(temp_proj, 'compiled_res.zip')
    unaligned_apk = os.path.join(temp_proj, 'app_unaligned.apk')
    aligned_apk = os.path.join(temp_proj, 'app_aligned.apk')
    temp_signed_apk = os.path.join(temp_proj, 'app_signed.apk')

    out_root_apk = os.path.join(repo_root, 'NextGen_Launcher_v1.1.apk')
    out_tools_apk = os.path.join(tools_dir, 'NextGen_Launcher.apk')

    # 1. Compile Resources with aapt2
    print('[*] Compiling resources with aapt2...')
    subprocess.run(
        [aapt2, 'compile', '--dir', res_dir, '-o', compiled_res],
        check=True,
        env=env,
    )

    # 2. Link Resources & generate R.java
    print('[*] Linking resources with aapt2...')
    subprocess.run(
        [
            aapt2, 'link',
            '-I', android_jar,
            '--manifest', manifest,
            '-o', unaligned_apk,
            compiled_res,
            '--java', gen_dir,
            '--auto-add-overlay',
        ],
        check=True,
        env=env,
    )

    # 3. Compile Java sources (pure Java 8, API 25-34)
    print('[*] Compiling Java sources with javac (-source 1.8 -target 1.8)...')
    java_files = []
    for scan_root in (gen_dir, src_dir):
        for root, _, files in os.walk(scan_root):
            for fname in sorted(files):
                if fname.endswith('.java'):
                    java_files.append(os.path.join(root, fname))
    if not java_files:
        raise RuntimeError('No .java files found to compile!')

    subprocess.run(
        [
            javac,
            '-encoding', 'UTF-8',
            '-source', '1.8',
            '-target', '1.8',
            '-Xlint:-options',
            '-cp', android_jar,
            '-d', bin_dir,
        ] + java_files,
        check=True,
        env=env,
    )

    # 4. Dex bytecode with D8 (--min-api 25 --release)
    # Pack .class files into a single jar to avoid Windows cmd.exe 8191-char limit in d8.bat.
    print('[*] Packing compiled classes into classes.jar...')
    class_files = []
    for root, _, files in os.walk(bin_dir):
        for fname in sorted(files):
            if fname.endswith('.class'):
                class_files.append(os.path.join(root, fname))
    if not class_files:
        raise RuntimeError('No .class files produced by javac!')
    class_files.sort()

    classes_jar = os.path.join(temp_proj, 'classes.jar')
    with zipfile.ZipFile(classes_jar, 'w', compression=zipfile.ZIP_STORED) as jf:
        for cf in class_files:
            rel = os.path.relpath(cf, bin_dir).replace(os.sep, '/')
            jf.write(cf, rel)

    print(f'[*] Converting {len(class_files)} classes to Dalvik DEX with d8 (--min-api 25 --release)...')
    subprocess.run(
        [
            d8,
            '--min-api', '25',
            '--release',
            '--lib', android_jar,
            '--output', dex_dir,
            classes_jar,
        ],
        check=True,
        env=env,
    )

    # 5. Add classes.dex (deflated for compact APK) into unaligned APK
    print('[*] Packaging classes.dex into APK...')
    classes_dex = os.path.join(dex_dir, 'classes.dex')
    with zipfile.ZipFile(unaligned_apk, 'a', compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(classes_dex, 'classes.dex')

    # 6. Zipalign APK
    print('[*] Zipaligning APK...')
    subprocess.run(
        [zipalign, '-f', '-p', '4', unaligned_apk, aligned_apk],
        check=True,
        env=env,
    )

    # 7. Sign APK with debug keystore
    print('[*] Signing APK with apksigner...')
    if not os.path.exists(debug_ks):
        os.makedirs(os.path.dirname(debug_ks), exist_ok=True)
        subprocess.run(
            [
                keytool, '-genkeypair',
                '-alias', 'androiddebugkey',
                '-keypass', 'android',
                '-keystore', debug_ks,
                '-storepass', 'android',
                '-dname', 'CN=Android Debug,O=Android,C=US',
                '-validity', '10000',
                '-keyalg', 'RSA',
                '-keysize', '2048',
            ],
            check=True,
            env=env,
        )

    subprocess.run(
        [
            apksigner, 'sign',
            '--ks', debug_ks,
            '--ks-pass', 'pass:android',
            '--key-pass', 'pass:android',
            '--ks-key-alias', 'androiddebugkey',
            '--out', temp_signed_apk,
            aligned_apk,
        ],
        check=True,
        env=env,
    )

    # 8. Verify signature
    print('[*] Verifying APK signature...')
    subprocess.run([apksigner, 'verify', temp_signed_apk], check=True, env=env)

    # 9. Copy outputs
    shutil.copy2(temp_signed_apk, out_root_apk)
    shutil.copy2(temp_signed_apk, out_tools_apk)

    size_bytes = os.path.getsize(out_root_apk)
    size_kb = size_bytes / 1024.0
    print('=' * 64)
    print(f'[+] SUCCESS: {out_root_apk}')
    print(f'[+] COPY   : {out_tools_apk}')
    print(f'[+] SIZE   : {size_kb:.2f} KB ({size_bytes} bytes)')
    if size_kb > 150.0:
        print(f'[!] WARNING: APK exceeds 150 KB target ({size_kb:.2f} KB)')
    print('=' * 64)


if __name__ == '__main__':
    try:
        build_launcher_apk()
    except subprocess.CalledProcessError as exc:
        print(f'[-] Build failed with exit code {exc.returncode}', file=sys.stderr)
        sys.exit(exc.returncode)
    except Exception as exc:
        print(f'[-] Build error: {exc}', file=sys.stderr)
        sys.exit(1)
