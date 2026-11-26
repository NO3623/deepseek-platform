@echo off
rem Rebuild local Docker images and recreate only the application services.
setlocal EnableExtensions EnableDelayedExpansion
cd /d "%~dp0"

set "SERVICES=backend llm-proxy nginx"
set "BUILD_RUNTIME=0"
set "RUNTIME_ONLY=0"
set "NO_CACHE="
set "PULL="

:parse_args
if "%~1"=="" goto args_done
if /I "%~1"=="all" (
  set "SERVICES="
  set "BUILD_RUNTIME=1"
  set "RUNTIME_ONLY=0"
  shift
  goto parse_args
)
if /I "%~1"=="backend" (
  set "SERVICES=backend"
  set "BUILD_RUNTIME=0"
  set "RUNTIME_ONLY=0"
  shift
  goto parse_args
)
if /I "%~1"=="llm-proxy" (
  set "SERVICES=llm-proxy"
  set "BUILD_RUNTIME=0"
  set "RUNTIME_ONLY=0"
  shift
  goto parse_args
)
if /I "%~1"=="frontend" (
  set "SERVICES=nginx"
  set "BUILD_RUNTIME=0"
  set "RUNTIME_ONLY=0"
  shift
  goto parse_args
)
if /I "%~1"=="runtime" (
  set "SERVICES="
  set "BUILD_RUNTIME=1"
  set "RUNTIME_ONLY=1"
  shift
  goto parse_args
)
if /I "%~1"=="--with-runtime" (
  set "BUILD_RUNTIME=1"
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
if /I "%~1"=="--pull" (
  set "PULL=--pull"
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
  exit /b 1
)
docker compose version >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Docker Compose V2 is required.
  exit /b 1
)
if not exist ".env" (
  echo [ERROR] docker\.env is missing.
  echo         Copy .env.example to .env and configure required values.
  exit /b 1
)
docker compose config --quiet
if errorlevel 1 (
  echo [ERROR] Compose configuration is invalid. Check docker\.env.
  exit /b 1
)

set "RUNTIME_IMAGE=dsh-runtime:0.2.2-rc.1"
for /f "usebackq tokens=1,* delims==" %%A in (".env") do (
  if /I "%%A"=="DSH_RUNTIME_IMAGE" set "RUNTIME_IMAGE=%%B"
)
set "RUNTIME_IMAGE=%RUNTIME_IMAGE: =%"

if "%BUILD_RUNTIME%"=="1" (
  echo.
  echo [1/4] Building DSH runtime image %RUNTIME_IMAGE%...
  docker build %NO_CACHE% %PULL% -t "%RUNTIME_IMAGE%" "%~dp0..\runtime"
  if errorlevel 1 goto build_failed
)

if "%RUNTIME_ONLY%"=="1" goto runtime_done

echo.
echo [2/4] Building application images...
if defined SERVICES (
  docker compose build %NO_CACHE% %PULL% %SERVICES%
) else (
  docker compose build %NO_CACHE% %PULL%
)
if errorlevel 1 goto build_failed

echo.
echo [3/4] Recreating application containers from local images (no build/pull)...
docker compose up -d --no-build --pull never --force-recreate backend llm-proxy nginx
if errorlevel 1 (
  echo [ERROR] Failed to recreate application containers.
  docker compose logs --tail=80 backend llm-proxy nginx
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
echo [4/4] Waiting for health at %BASE%/api/health ...
where curl.exe >nul 2>nul
if errorlevel 1 (
  echo [WARN] curl.exe is unavailable; skipped HTTP health check.
  goto verify_containers
)
set /a TRY=0
:wait_loop
set /a TRY+=1
curl.exe -fsS --max-time 3 -o NUL "%BASE%/api/health" >nul 2>nul
if not errorlevel 1 goto verify_containers
if %TRY% GEQ 40 (
  echo [ERROR] Application did not become healthy within 120 seconds.
  docker compose logs --tail=100 backend llm-proxy nginx
  exit /b 1
)
ping -n 4 127.0.0.1 >nul
goto wait_loop

:verify_containers
echo.
echo [INFO] Application containers:
docker compose ps backend llm-proxy nginx
echo.
echo [INFO] App: %BASE%/
echo [INFO] Admin: %BASE%/admin
echo [INFO] Runtime image: %RUNTIME_IMAGE%
echo [DONE] Rebuild and restart completed.
exit /b 0

:runtime_done
echo.
echo [DONE] Runtime image built: %RUNTIME_IMAGE%
echo        Running services were not restarted.
exit /b 0

:build_failed
echo [ERROR] Image build failed. Running containers were not replaced.
exit /b 1

:usage
echo Usage: rebuild.bat [all^|backend^|llm-proxy^|frontend^|runtime] [--with-runtime^|--skip-runtime] [--no-cache] [--pull]
echo.
echo   no option       Rebuild backend + llm-proxy + nginx, then recreate only these services
echo   backend         Rebuild/recreate backend only
echo   llm-proxy       Rebuild/recreate llm-proxy only
echo   frontend        Rebuild/recreate nginx frontend only
echo   runtime         Build only the DSH runtime image; do not restart services
echo   all             Rebuild app images + DSH runtime; recreate app services only
echo   --with-runtime  Also rebuild the DSH runtime for the selected app build
echo   --skip-runtime  Skip runtime even with "all"
echo   --no-cache      Disable Docker build cache
echo   --pull          Pull newer base images during build; omit for offline/local-cache builds
echo.
echo Examples:
echo   rebuild.bat
echo   rebuild.bat backend --with-runtime
echo   rebuild.bat all --no-cache
echo   rebuild.bat runtime
exit /b 0

:usage_error
echo.
call :usage
exit /b 2
