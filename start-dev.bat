@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

REM ============================================================
REM  wechat 一键开发启动脚本（Windows）
REM  1) 启动后端 wechat-server (Spring Boot, 端口 8080)
REM  2) 启动前端 wechat-desktop (Electron + Vite)
REM  前置：JDK 17+、Maven 3.8+、Node 18+、MySQL 8.0 已就绪
REM ============================================================

set ROOT=%~dp0
cd /d "%ROOT%"

echo [1/4] 检查依赖工具...
where java >nul 2>nul || (echo [错误] 未找到 java，请安装 JDK 17+ & pause & exit /b 1)
where mvn  >nul 2>nul || (echo [错误] 未找到 mvn，请安装 Maven 3.8+ & pause & exit /b 1)
where node >nul 2>nul || (echo [错误] 未找到 node，请安装 Node 18+ & pause & exit /b 1)

echo [2/4] 检查环境变量...
if not defined WECHAT_JWT_SECRET (
    echo [提示] 未设置 WECHAT_JWT_SECRET，使用开发默认值（仅限本地调试）
    set WECHAT_JWT_SECRET=dev-only-secret-key-please-change-in-production-0123456789abcdef-EXTRA-PADDING-TO-64-BYTES
)
if not defined WECHAT_DB_URL      set WECHAT_DB_URL=jdbc:mysql://localhost:3306/wechat_im?useUnicode=true^&characterEncoding=utf8^&serverTimezone=Asia/Shanghai^&useSSL=false^&allowPublicKeyRetrieval=true
if not defined WECHAT_DB_USERNAME set WECHAT_DB_USERNAME=root
if not defined WECHAT_DB_PASSWORD set WECHAT_DB_PASSWORD=root

echo [3/4] 启动后端 wechat-server ...
start "wechat-server" cmd /k "cd /d %ROOT%wechat-server && mvn spring-boot:run"

echo 等待后端启动（8 秒）...
timeout /t 8 /nobreak >nul

echo [4/4] 启动前端 wechat-desktop ...
if not exist "%ROOT%wechat-desktop\node_modules" (
    echo 首次运行，安装前端依赖...
    pushd "%ROOT%wechat-desktop"
    call npm install
    popd
)
start "wechat-desktop" cmd /k "cd /d %ROOT%wechat-desktop && npm run dev"

echo.
echo 启动完成：
echo   后端 API  : http://localhost:8080
echo   WebSocket : ws://localhost:8080/ws
echo   桌面应用由 Electron 自动弹出
echo.
endlocal