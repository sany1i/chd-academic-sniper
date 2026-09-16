@echo off
chcp 65001 >nul
cd /d "%~dp0"
title 备用方式 - 从微信剪贴板提取 Token
echo ========================================================
echo   备用方式 - 从微信剪贴板提取 Token
echo ========================================================
echo.
echo   【备用方式】微信复制链接 → 自动提取 Token
echo.
echo   本窗口启动后，请在手机微信打开"学术活动"页面，
echo   点右上角"..."→"复制链接"，本程序会自动提取并写入配置。
echo.
echo [提示] 正在启动，请稍候...
echo.
if exist "bin\node.exe" (
    "bin\node.exe" tools\auto_login.js
) else (
    where node >nul 2>nul
    if %errorlevel% equ 0 (
        node tools\auto_login.js
    ) else (
        echo [错误] 未检测到内置运行时或系统 Node.js！
        echo 请确保解压时完整保留了 bin 文件夹。
        pause
    )
)
if errorlevel 1 (
    echo.
    echo [错误] 程序异常退出 - 错误码 %errorlevel% - 窗口即将关闭。
    echo 请查看上方报错信息。常见原因：端口 3000 已被其它实例占用、
    echo 网络不通/代理拦截、或 Node 运行环境异常。
    pause
)
pause
