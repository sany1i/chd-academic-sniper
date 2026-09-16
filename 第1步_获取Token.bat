@echo off
chcp 65001 >nul
cd /d "%~dp0"
title 第 1 步 - 获取 Token（微信扫码，自动写入配置）
echo ========================================================
echo   第 1 步 - 获取 Token（微信扫码，自动写入配置）
echo ========================================================
echo.
echo   【第 1 步】获取 Token（只需做一次，长期有效）
echo.
echo   接下来会自动打开一个浏览器窗口并进入学校"学术活动"页面，
echo   请用手机微信"扫一扫"登录；登录成功后窗口会自动关闭，
echo   Token 会自动写入配置，然后就可以进入第 2 步了。
echo.
echo [提示] 正在启动，请稍候...
echo.
if exist "bin\node.exe" (
    "bin\node.exe" tools\cdp_login.js
) else (
    where node >nul 2>nul
    if %errorlevel% equ 0 (
        node tools\cdp_login.js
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
