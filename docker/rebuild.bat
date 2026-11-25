@echo off
rem Rebuild the Docker images for this platform and recreate the containers.
rem Docker images are immutable snapshots: changing source code on the host
rem does not affect a running container until the image is rebuilt.
setlocal EnableExtensions EnableDelayedExpansion
cd /d "%~dp0"

set "SERVICES=backend llm-proxy nginx"
set "NO_CACHE="
set "BUILD_RUNTIME=1"

:parse_args
if "%~1"=="" goto args_done
if /I "%~1"=="all" (
  set "SERVICES="
  set "BUILD_RUNTIME=1"
  shift
  goto parse_args
)
if /I "%~1"=="backend" (
  set "SERVICES=backend"
  set "BUILD_RUNTIME=1"
  shift
  goto parse_args
)
if /I "%~1"=="frontend" (
  set "SERVICES=nginx"
  set "BUILD_RUNTIME=0"
  shift
  goto parse_args
)
if /I "%~1"=="llm-proxy" (
  set "SERVICES=llm-proxy"
  set "BUILD_RUNTIME=0"
  shift
  goto parse_args
)
if /I "%~1"=="--skip-runtime" (
  set "BUILD_RUNTIME=0"
  shift
  goto parse_args
)
if /I "%~1"=="--no-cache" (
  set "NO_CACHE=--no-cache"
  shift
  goto parse_args
)
if /I "%~1"=="nocache" (
  set "NO_CACHE=--no-cache"
  shift
  goto parse_args
)
if /I "%~1"=="-h" goto usage
if /I "%~1"=="--help" goto usage
echo [ERROR] Unknown argument: %~1
goto usage_error

:args_done
echo [INFO] Working directory: %CD%

where docker >nul 2>nul
if errorlevel 1 (
  echo [ERROR] docker CLI was not found in PATH.
  exit /b 1
)

docker info >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Docker daemon is not running or not reachable.
  echo         Start Docker Desktop and retry.
  exit /b 1
)

set "COMPOSE=docker compose"
docker compose version >nul 2>nul
if errorlevel 1 (
  where docker-compose >nul 2>nul
  if errorlevel 1 (
    echo [ERROR] Neither "docker compose" nor "docker-compose" is available.
    exit /b 1
  )
  set "COMPOSE=docker-compose"
)

if not exist ".env" (
  echo [ERROR] docker\.env is missing.
  echo         Create it with DB_*, PLATFORM_ADMIN_TOKEN, PROXY_SIGNING_SECRET, LLM_API_KEY and HTTP_PORT.
  exit /b 1
)

if "%BUILD_RUNTIME%"=="1" (
  echo.
  echo [1/4] Building DSH runtime image...
  docker build %NO_CACHE% -t dsh-runtime:0.2.2-rc.1 "%~dp0..\runtime"
  if errorlevel 1 goto build_failed
)

echo.
echo [2/4] Building Docker service images...
if defined SERVICES (
  %COMPOSE% build %NO_CACHE% %SERVICES%
) else (
  %COMPOSE% build %NO_CACHE%
)
if errorlevel 1 goto build_failed

echo.
echo [3/4] Recreating containers...
%COMPOSE% up -d --remove-orphans
if errorlevel 1 (
  echo [ERROR] Failed to recreate containers. Existing containers may still be running.
  exit /b 1
)

set "PORT=80"
for /f "usebackq tokens=1,* delims==" %%A in (".env") do (
  if /I "%%A"=="HTTP_PORT" set "PORT=%%B"
)
set "PORT=%PORT: =%"
if "%PORT%"=="" set "PORT=80"
set "BASE=http://localhost"
if not "%PORT%"=="80" set "BASE=http://localhost:%PORT%"

echo.
echo [4/4] Waiting for backend health at %BASE%/api/health ...
where curl.exe >nul 2>nul
if errorlevel 1 (
  echo [WARN] curl.exe not found; skipping the health check.
  goto verify_title
)

set /a TRY=0
:wait_loop
set /a TRY+=1
curl.exe -fsS --max-time 3 -o NUL "%BASE%/api/health" >nul 2>nul
if not errorlevel 1 goto verify_title
if %TRY% GEQ 40 (
  echo [WARN] Backend did not report healthy within 120 seconds.
  echo        Inspect logs with: %COMPOSE% logs --tail=100 backend
  goto verify_title
)
ping -n 4 127.0.0.1 >nul
goto wait_loop

:verify_title
echo.
echo [INFO] Checking the frontend bundle baked into the nginx image...
set "NGINX_ID="
for /f "delims=" %%I in ('%COMPOSE% ps -q nginx 2^>nul') do set "NGINX_ID=%%I"
if not defined NGINX_ID (
  echo [WARN] nginx container is not running; bundle check skipped.
  goto summary
)

docker exec %NGINX_ID% grep -q "AI-powered" /usr/share/nginx/html/index.html >nul 2>nul
if errorlevel 1 (
  echo [WARN] The image does not contain the latest frontend build.
  echo        Re-run with --no-cache or check the nginx build context.
) else (
  echo [INFO] Latest frontend bundle detected in the nginx image.
)

:summary
echo.
echo [DONE] Rebuild finished.
echo        App:   %BASE%/
echo        Admin: %BASE%/admin
echo        Use Ctrl+F5 in the browser to bypass previously cached assets.
exit /b 0

:build_failed
echo [ERROR] Image build failed. Existing containers were not replaced.
exit /b 1

:usage
echo Usage: rebuild.bat [all^|backend^|llm-proxy^|frontend] [--no-cache] [--skip-runtime]
echo.
echo   no option     Rebuild DSH runtime + backend + llm-proxy + nginx
echo   backend       Rebuild DSH runtime + backend, then recreate containers
echo   llm-proxy     Rebuild only the llm-proxy image
echo   frontend      Rebuild only the nginx/frontend image
echo   all           Rebuild DSH runtime and every buildable service
echo   --skip-runtime Skip the DSH runtime image rebuild
echo   --no-cache    Disable Docker build cache
echo.
echo Examples:
echo   rebuild.bat
echo   rebuild.bat frontend
echo   rebuild.bat all --no-cache
exit /b 0

:usage_error
echo.
call :usage
exit /b 2
