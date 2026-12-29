package com.nextgen.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.Locale;

public class SysInfoReader {
    public static final int TEMP_COLOR_WARM = 0xFFFBBF24;
    public static final int TEMP_COLOR_HOT = 0xFFF87171;

    private static final String[] THERMAL_PATHS = {
            "/sys/class/thermal/thermal_zone0/temp",
            "/sys/class/thermal/thermal_zone1/temp",
            "/sys/class/thermal/thermal_zone2/temp"
    };

    private static final String[] CPU_FREQ_PATHS = {
            "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq",
            "/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_cur_freq"
    };

    public static class Snapshot {
        public int cpuTempC;
        public int cpuFreqMhz;
        public int ramUsedPct;
        public long ramFreeMb;
        public long ramTotalMb;
        public String storageFree;
        public String storageTotal;
        public String ip;
        public String netType;
        public String uptime;
        public boolean isEthernet;
        public boolean isConnected;
    }

    public static Snapshot read(Context ctx) {
        Snapshot s = new Snapshot();
        s.cpuTempC = readCpuTempC();
        s.cpuFreqMhz = readCpuFreqMhz();
        readMemory(ctx, s);
        readStorage(s);
        readNetwork(ctx, s);
        s.uptime = formatUptime(SystemClock.elapsedRealtime());
        return s;
    }

    public static int getTempColor(int tempC, int accentColor) {
        if (tempC >= 75) return TEMP_COLOR_HOT;
        if (tempC >= 60) return TEMP_COLOR_WARM;
        return accentColor;
    }

    public static String formatSizeGb(long bytes) {
        if (bytes <= 0L) return "0.0G";
        double gb = (double) bytes / (1024.0 * 1024.0 * 1024.0);
        return String.format(Locale.US, "%.1fG", gb);
    }

    public static String formatUptime(long ms) {
        if (ms < 0L) ms = 0L;
        long totalMin = ms / 60000L;
        long days = totalMin / (24L * 60L);
        long hours = (totalMin % (24L * 60L)) / 60L;
        long mins = totalMin % 60L;
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        if (hours > 0) {
            return hours + "h " + mins + "m";
        }
        return mins + "m";
    }

    private static int readCpuTempC() {
        for (String path : THERMAL_PATHS) {
            String raw = readFirstLine(path);
            if (raw == null) continue;
            try {
                double val = Double.parseDouble(raw);
                if (val > 1000.0) {
                    val /= 1000.0;
                } else if (val > 150.0) {
                    val /= 10.0;
                }
                int temp = (int) Math.round(val);
                if (temp >= 5 && temp <= 125) {
                    return temp;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static int readCpuFreqMhz() {
        for (String path : CPU_FREQ_PATHS) {
            String raw = readFirstLine(path);
            if (raw == null) continue;
            try {
                long khz = Long.parseLong(raw);
                if (khz > 10000L) {
                    return (int) Math.round(khz / 1000.0);
                }
                if (khz > 0L) {
                    return (int) khz;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static void readMemory(Context ctx, Snapshot out) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/meminfo"));
            long totalKb = 0L;
            long availKb = 0L;
            long freeKb = 0L;
            long buffersKb = 0L;
            long cachedKb = 0L;
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    totalKb = parseMemKb(line);
                } else if (line.startsWith("MemAvailable:")) {
                    availKb = parseMemKb(line);
                } else if (line.startsWith("MemFree:")) {
                    freeKb = parseMemKb(line);
                } else if (line.startsWith("Buffers:")) {
                    buffersKb = parseMemKb(line);
                } else if (line.startsWith("Cached:")) {
                    cachedKb = parseMemKb(line);
                }
            }
            if (totalKb > 0L) {
                if (availKb <= 0L) {
                    availKb = freeKb + buffersKb + cachedKb;
                }
                availKb = Math.max(0L, Math.min(totalKb, availKb));
                long usedKb = totalKb - availKb;
                out.ramTotalMb = totalKb / 1024L;
                out.ramFreeMb = availKb / 1024L;
                out.ramUsedPct = (int) Math.max(0L, Math.min(100L, (usedKb * 100L) / totalKb));
                return;
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable ignored) {
                }
            }
        }

        try {
            if (ctx != null) {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                    am.getMemoryInfo(mi);
                    if (mi.totalMem > 0L) {
                        out.ramTotalMb = mi.totalMem / (1024L * 1024L);
                        out.ramFreeMb = mi.availMem / (1024L * 1024L);
                        long used = mi.totalMem - mi.availMem;
                        out.ramUsedPct = (int) Math.max(0L, Math.min(100L, (used * 100L) / mi.totalMem));
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        out.ramTotalMb = 0L;
        out.ramFreeMb = 0L;
        out.ramUsedPct = 0;
    }

    private static long parseMemKb(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length >= 2) {
            try {
                return Long.parseLong(parts[1]);
            } catch (NumberFormatException ignored) {
            }
        }
        return 0L;
    }

    private static void readStorage(Snapshot out) {
        String[] paths = new String[]{
                Environment.getDataDirectory().getPath(),
                Environment.getExternalStorageDirectory().getPath()
        };
        for (String path : paths) {
            try {
                StatFs stat = new StatFs(path);
                long total = stat.getTotalBytes();
                long free = stat.getAvailableBytes();
                if (total > 0L) {
                    out.storageFree = formatSizeGb(free);
                    out.storageTotal = formatSizeGb(total);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        out.storageFree = "--";
        out.storageTotal = "--";
    }

    @SuppressWarnings("deprecation")
    private static void readNetwork(Context ctx, Snapshot out) {
        boolean connected = false;
        boolean ethernet = false;
        String netType = "OFFLINE";

        try {
            if (ctx != null) {
                ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    NetworkInfo active = cm.getActiveNetworkInfo();
                    if (active != null && active.isConnected()) {
                        connected = true;
                        int type = active.getType();
                        if (type == ConnectivityManager.TYPE_ETHERNET) {
                            ethernet = true;
                            netType = "ETH";
                        } else if (type == ConnectivityManager.TYPE_WIFI) {
                            netType = "Wi-Fi";
                        } else {
                            String name = active.getTypeName();
                            netType = (name != null && name.length() > 0) ? name.toUpperCase(Locale.US) : "NET";
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        String[] ipInfo = findPreferredIpv4();
        String ip = ipInfo[0];
        String iface = ipInfo[1];
        if (!connected && ip != null && !ip.startsWith("169.254.")) {
            connected = true;
            if (iface != null && (iface.startsWith("wlan") || iface.startsWith("wl"))) {
                ethernet = false;
                netType = "Wi-Fi";
            } else {
                ethernet = true;
                netType = "ETH";
            }
        }

        out.isConnected = connected;
        out.isEthernet = ethernet;
        out.netType = netType;
        out.ip = (ip != null && ip.length() > 0) ? ip : "--";
    }

    private static String[] findPreferredIpv4() {
        String ethIp = null;
        String ethName = null;
        String wlanIp = null;
        String wlanName = null;
        String otherIp = null;
        String otherName = null;
        String linkLocalIp = null;
        String linkLocalName = null;

        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return new String[]{null, null};
            while (ifaces.hasMoreElements()) {
                NetworkInterface intf = ifaces.nextElement();
                if (intf == null || intf.isLoopback() || !intf.isUp()) continue;
                String name = intf.getName() != null ? intf.getName().toLowerCase(Locale.US) : "";
                Enumeration<InetAddress> addrs = intf.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr == null || addr.isLoopbackAddress() || !(addr instanceof Inet4Address)) continue;
                    String host = addr.getHostAddress();
                    if (host == null || host.length() == 0) continue;
                    if (host.startsWith("169.254.")) {
                        if (linkLocalIp == null) {
                            linkLocalIp = host;
                            linkLocalName = name;
                        }
                        continue;
                    }
                    if (name.startsWith("eth")) {
                        if (ethIp == null) {
                            ethIp = host;
                            ethName = name;
                        }
                    } else if (name.startsWith("wlan") || name.startsWith("wl")) {
                        if (wlanIp == null) {
                            wlanIp = host;
                            wlanName = name;
                        }
                    } else {
                        if (otherIp == null) {
                            otherIp = host;
                            otherName = name;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (ethIp != null) return new String[]{ethIp, ethName};
        if (wlanIp != null) return new String[]{wlanIp, wlanName};
        if (otherIp != null) return new String[]{otherIp, otherName};
        return new String[]{linkLocalIp, linkLocalName};
    }

    private static String readFirstLine(String path) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
