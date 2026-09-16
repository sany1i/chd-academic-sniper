@echo off
chcp 65001 >nul
cd /d "%~dp0"
title 第 2 步 - 启动抢票助手（自动打开控制大屏）
echo ========================================================
echo   第 2 步 - 启动抢票助手（自动打开控制大屏）
echo ========================================================
echo.
echo   【第 2 步】启动抢票大屏
echo.
echo   启动后会自动打开浏览器页面：http://localhost:3000
echo   若浏览器没有自动打开，请手动在浏览器地址栏输入上面这个网址。

REM 已绑定 Token（第 1 步做过）时无需再操作；未绑定时页面会自动提示。
echo.
echo [提示] 正在启动，请稍候...
echo.
if exist "bin\node.exe" (
    "bin\node.exe" index.js
) else (
    where node >nul 2>nul
    if %errorlevel% equ 0 (
        node index.js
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
