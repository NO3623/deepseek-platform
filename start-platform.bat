@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul

set "ROOT=%~dp0"
if "%ROOT:~-1%"=="\" set "ROOT=%ROOT:~0,-1%"
set "DOCKER_DIR=%ROOT%\docker"
set "ENV_FILE=%DOCKER_DIR%\.env"
set "ENV_EXAMPLE=%DOCKER_DIR%\.env.example"
set "LOG_DIR=%ROOT%\logs"
set "HTTP_PORT=8088"
set "LLM_UPSTREAM="
set "DO_PAUSE=1"
set "BUILD=0"

if /i "%~1"=="--no-pause" set "DO_PAUSE=0"
if /i "%~2"=="--no-pause" set "DO_PAUSE=0"
if /i "%~1"=="--build" set "BUILD=1"
if /i "%~2"=="--build" set "BUILD=1"
if /i "%~1"=="--help" goto :usage
if /i "%~1"=="-h" goto :usage

echo.
echo ============================================================
echo   DeepSeek 数据加工平台 - 一键启动
echo ============================================================
echo.

where docker >nul 2>&1
if errorlevel 1 (
  echo [ERROR] 未找到 docker 命令，请先安装 Docker Desktop。
  goto :fail
)

if not exist "%ENV_FILE%" (
  if exist "%ENV_EXAMPLE%" (
    copy /y "%ENV_EXAMPLE%" "%ENV_FILE%" >nul
    echo [ERROR] 已生成 docker\.env，请填写 DEEPSEEK_API_KEY、PLATFORM_ADMIN_TOKEN 等配置后重新运行。
  ) else (
    echo [ERROR] 缺少 docker\.env 配置文件。
  )
  goto :fail
)

for /f "usebackq tokens=1,* delims==" %%A in (`findstr /b /c:"HTTP_PORT=" "%ENV_FILE%"`) do set "HTTP_PORT=%%B"
for /f "usebackq tokens=1,* delims==" %%A in (`findstr /b /c:"LLM_UPSTREAM=" "%ENV_FILE%"`) do set "LLM_UPSTREAM=%%B"
set "HTTP_PORT=%HTTP_PORT: =%"
if "%HTTP_PORT%"=="" set "HTTP_PORT=8088"

if not exist "%LOG_DIR%" mkdir "%LOG_DIR%" >nul 2>&1

call :ensure_docker
if errorlevel 1 goto :fail

echo %LLM_UPSTREAM% | findstr /i /c:"host.docker.internal:9099" /c:"127.0.0.1:9099" /c:"localhost:9099" >nul
if errorlevel 1 (
  echo [INFO] LLM_UPSTREAM 未指向本机 mock，跳过 mock LLM。
) else (
  call :ensure_mock
)

echo.
echo [INFO] 启动平台容器...
pushd "%DOCKER_DIR%" >nul
if "%BUILD%"=="1" (
  echo [INFO] 重新构建镜像，可能需要几分钟...
  docker compose --env-file .env build
  if errorlevel 1 (
    popd >nul
    echo [ERROR] 镜像构建失败。
    goto :fail
  )
)
docker compose --env-file .env up -d
if errorlevel 1 (
  popd >nul
  echo [ERROR] docker compose up 失败。
  goto :fail
)
popd >nul

call :wait_health
if errorlevel 1 goto :fail

echo.
echo ============================================================
echo   [OK] 平台已启动
echo ============================================================
echo   工作台:   http://localhost:%HTTP_PORT%/  ^(先打开 /u/^<token^> 专属链接^)
echo   管理后台: http://localhost:%HTTP_PORT%/admin
echo   管理令牌: docker\.env 中的 PLATFORM_ADMIN_TOKEN
echo   mock日志: %LOG_DIR%\mock-llm.log
echo.
pushd "%DOCKER_DIR%" >nul
docker compose --env-file .env ps
popd >nul
echo.
if "%DO_PAUSE%"=="1" pause
exit /b 0

:usage
echo 用法: start-platform.bat [--build] [--no-pause]
echo.
echo   --build      启动前重新构建镜像
echo   --no-pause   结束后不暂停窗口（适合脚本调用）
exit /b 0

:ensure_docker
docker info >nul 2>&1
if not errorlevel 1 (
  echo [OK] Docker 引擎已运行
  exit /b 0
)

rem Docker CLI may briefly fail during wake-up; retry before launching Desktop.
for /l %%i in (1,1,3) do (
  timeout /t 2 /nobreak >nul 2>&1
  docker info >nul 2>&1
  if not errorlevel 1 (
    echo [OK] Docker 引擎已运行
    exit /b 0
  )
)

echo [INFO] Docker 引擎未运行，尝试启动 Docker Desktop...
set "DOCKER_EXE="
if exist "%ProgramFiles%\Docker\Docker\Docker Desktop.exe" set "DOCKER_EXE=%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
if not defined DOCKER_EXE if exist "%LOCALAPPDATA%\Programs\DockerDesktop\Docker Desktop.exe" set "DOCKER_EXE=%LOCALAPPDATA%\Programs\DockerDesktop\Docker Desktop.exe"
if not defined DOCKER_EXE if exist "%ProgramFiles(x86)%\Docker\Docker\Docker Desktop.exe" set "DOCKER_EXE=%ProgramFiles(x86)%\Docker\Docker\Docker Desktop.exe"
if not defined DOCKER_EXE (
  for /f "tokens=2,*" %%A in ('reg query "HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Docker Desktop" /v InstallLocation 2^>nul ^| findstr /i "InstallLocation"') do (
    if exist "%%B\Docker Desktop.exe" set "DOCKER_EXE=%%B\Docker Desktop.exe"
  )
)

if not defined DOCKER_EXE (
  echo [ERROR] 未找到 Docker Desktop.exe，请手动启动 Docker Desktop 后重试。
  exit /b 1
)

start "" "%DOCKER_EXE%"
echo [INFO] 等待 Docker 引擎就绪（最多 180 秒）...
for /l %%i in (1,1,90) do (
  docker info >nul 2>&1
  if not errorlevel 1 (
    echo [OK] Docker 引擎已就绪
    exit /b 0
  )
  timeout /t 2 /nobreak >nul 2>&1
)
echo [ERROR] Docker 引擎启动超时。
exit /b 1

:ensure_mock
powershell -NoProfile -Command "if (Get-NetTCPConnection -State Listen -LocalPort 9099 -ErrorAction SilentlyContinue) { exit 0 } else { exit 1 }" >nul 2>&1
if not errorlevel 1 (
  echo [OK] mock LLM 已在运行（9099）
  exit /b 0
)

where node >nul 2>&1
if errorlevel 1 (
  echo [WARN] 未找到 node，无法启动 mock LLM；真实模型配置不受影响。
  exit /b 0
)

echo [INFO] 启动 mock LLM（9099）...
powershell -NoProfile -Command "Start-Process -FilePath 'node' -ArgumentList '\"%ROOT%\scripts\mock-llm.js\"' -WorkingDirectory '%ROOT%' -RedirectStandardOutput '%LOG_DIR%\mock-llm.log' -RedirectStandardError '%LOG_DIR%\mock-llm.err.log' -WindowStyle Hidden"
for /l %%i in (1,1,10) do (
  timeout /t 1 /nobreak >nul 2>&1
  powershell -NoProfile -Command "if (Get-NetTCPConnection -State Listen -LocalPort 9099 -ErrorAction SilentlyContinue) { exit 0 } else { exit 1 }" >nul 2>&1
  if not errorlevel 1 (
    echo [OK] mock LLM 已启动（9099）
    exit /b 0
  )
)
echo [WARN] mock LLM 未监听 9099，请查看 %LOG_DIR%\mock-llm.err.log
exit /b 0

:wait_health
echo [INFO] 等待后端健康检查...
timeout /t 3 /nobreak >nul 2>&1
for /l %%i in (1,1,90) do (
  if %%i==10 (
    echo [WARN] 健康检查仍未通过，重启 nginx 以恢复主机端口转发...
    docker restart dsh-platform-nginx-1 >nul 2>&1
  )
  powershell -NoProfile -Command "try { $r = Invoke-RestMethod -Uri 'http://127.0.0.1:%HTTP_PORT%/api/health' -TimeoutSec 3; if ($r.status -eq 'ok') { exit 0 } } catch {}; exit 1" >nul 2>&1
  if not errorlevel 1 (
    echo [OK] 健康检查通过
    exit /b 0
  )
  timeout /t 2 /nobreak >nul 2>&1
)
echo [ERROR] 健康检查超时，请执行 docker compose logs backend 查看日志。
exit /b 1

:fail
echo.
echo [FAILED] 启动失败，请查看上面的错误信息。
if "%DO_PAUSE%"=="1" pause
exit /b 1
