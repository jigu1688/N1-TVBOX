@echo off
chcp 936 >nul
title 斐讯 N1 NextGen TV - 一键打包固件 (v21 国际版)

echo ========================================================
echo   斐讯 N1 NextGen TV 旗舰固件 (v21 国际纯净版)
echo   [NextGen 桌面 v1.2 + 电源菜单 + 小米遥控修复 + microG]
echo ========================================================
echo.

python tools/build_v18_6_global.py

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [!] 固件打包失败，请检查上方日志。
    pause
    exit /b 1
)

echo.
echo ========================================================
echo [成功] 固件打包完成！目标文件: N1_NextGen_TV_v21_Global_Release.img
echo ========================================================
pause
