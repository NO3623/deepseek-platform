@echo off
rem Start the platform in development mode (H2 + mock runtime + Vite).
rem No Docker image is built or started by this script.
setlocal EnableExtensions EnableDelayedExpansion

set "ROOT=%~dp0"
set "BACKEND_DIR=%ROOT%backend"
set "FRONTEND_DIR=%ROOT%frontend"
set "BACKEND_PORT="
set "FRONTEND_PORT="
set "OPEN_BROWSER=0"
set "DRY_RUN=0"

:parse_args
if "%~1"=="" goto args_done
if /I "%~1"=="--port" (
  if "%~2"=="" (
    echo [ERROR] --port requires a value.
    goto usage_error
  )
  set "BACKEND_PORT=%~2"
  shift
  shift
  goto parse_args
)
if /I "%~1"=="--frontend-port" (
  if "%~2"=="" (
    echo [ERROR] --frontend-port requires a value.
    goto usage_error
  )
  set "FRONTEND_PORT=%~2"
  shift
  shift
  goto parse_args
)
if /I "%~1"=="--open" (
  set "OPEN_BROWSER=1"
  shift
  goto parse_args
)
if /I "%~1"=="--dry-run" (
  set "DRY_RUN=1"
  shift
  goto parse_args
)
if /I "%~1"=="-h" goto usage
if /I "%~1"=="--help" goto usage
echo [ERROR] Unknown argument: %~1
goto usage_error

:args_done
if not exist "%BACKEND_DIR%\pom.xml" (
  echo [ERROR] backend\pom.xml not found under %ROOT%
  exit /b 1
)
if not exist "%FRONTEND_DIR%\package.json" (
  echo [ERROR] frontend\package.json not found under %ROOT%
  exit /b 1
)

rem Prefer user-level toolchains, then the portable toolchain used on this machine.
if defined JAVA_HOME if not exist "%JAVA_HOME%\bin\java.exe" set "JAVA_HOME="
if defined MAVEN_HOME if not exist "%MAVEN_HOME%\bin\mvn.cmd" set "MAVEN_HOME="
if defined NODE_HOME if not exist "%NODE_HOME%\npm.cmd" set "NODE_HOME="
if not defined JAVA_HOME if exist "G:\lijx\path_home\jdk\bin\java.exe" set "JAVA_HOME=G:\lijx\path_home\jdk"
if not defined MAVEN_HOME if exist "G:\lijx\path_home\maven\bin\mvn.cmd" set "MAVEN_HOME=G:\lijx\path_home\maven"
if not defined NODE_HOME if exist "G:\lijx\path_home\node\npm.cmd" set "NODE_HOME=G:\lijx\path_home\node"

if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
if defined MAVEN_HOME set "PATH=%MAVEN_HOME%\bin;%PATH%"
if defined NODE_HOME set "PATH=%NODE_HOME%;%PATH%"

where java >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Java 17 was not found. Set JAVA_HOME or add java to PATH.
  exit /b 1
)
where mvn >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Maven was not found. Set MAVEN_HOME or add mvn to PATH.
  exit /b 1
)
where npm >nul 2>nul
if errorlevel 1 (
  echo [ERROR] npm was not found. Set NODE_HOME or add npm to PATH.
  exit /b 1
)

if not defined BACKEND_PORT (
  call :pick_backend_port
  if errorlevel 1 exit /b 1
) else (
  call :port_is_free %BACKEND_PORT%
  if errorlevel 1 (
    echo [ERROR] Backend port %BACKEND_PORT% is already in use.
    exit /b 1
  )
)

if not defined FRONTEND_PORT (
  call :pick_frontend_port
  if errorlevel 1 exit /b 1
) else (
  call :port_is_free %FRONTEND_PORT%
  if errorlevel 1 (
    echo [ERROR] Frontend port %FRONTEND_PORT% is already in use.
    exit /b 1
  )
)

echo.
echo [INFO] Root:      %ROOT%
echo [INFO] Backend:   http://localhost:%BACKEND_PORT%  (dev profile: H2 + mock runtime)
echo [INFO] Frontend:  http://localhost:%FRONTEND_PORT%
echo [INFO] Admin:     http://localhost:%FRONTEND_PORT%/admin  (dev token: dev-admin-token)
echo [INFO] Login:     use http://localhost:%FRONTEND_PORT%/u/^<token^> from the admin console
echo.

if "%DRY_RUN%"=="1" (
  echo [DRY-RUN] Backend command:
  echo    mvn -B -ntp spring-boot:run -Dspring-boot.run.profiles=dev -Dspring-boot.run.arguments=--server.port=%BACKEND_PORT%
  echo [DRY-RUN] Frontend command:
  echo    set VITE_BACKEND_URL=http://localhost:%BACKEND_PORT%^&^& npm run dev -- --host localhost --port %FRONTEND_PORT% --strictPort
  exit /b 0
)

if not exist "%FRONTEND_DIR%\node_modules" (
  echo [INFO] frontend\node_modules is missing; running npm install...
  pushd "%FRONTEND_DIR%"
  call npm install --no-audit --no-fund
  if errorlevel 1 (
    popd
    echo [ERROR] npm install failed.
    exit /b 1
  )
  popd
)

echo [INFO] Starting backend in a new window...
start "dsh-backend-dev" /D "%BACKEND_DIR%" cmd /k "mvn -B -ntp spring-boot:run -Dspring-boot.run.profiles=dev -Dspring-boot.run.arguments=--server.port=%BACKEND_PORT%"

echo [INFO] Starting frontend in a new window...
start "dsh-frontend-dev" /D "%FRONTEND_DIR%" cmd /k "set VITE_BACKEND_URL=http://localhost:%BACKEND_PORT%&&npm run dev -- --host localhost --port %FRONTEND_PORT% --strictPort"

echo [INFO] Waiting for backend health...
where curl.exe >nul 2>nul
if errorlevel 1 (
  echo [WARN] curl.exe not found; skipping the health check.
  goto started
)

set /a TRY=0
:wait_health
set /a TRY+=1
curl.exe -fsS --max-time 3 -o NUL "http://localhost:%BACKEND_PORT%/api/health" >nul 2>nul
if not errorlevel 1 goto started
if %TRY% GEQ 60 (
  echo [WARN] Backend did not become healthy within 180 seconds.
  echo        Check the "dsh-backend-dev" window for the Maven output.
  goto started
)
ping -n 4 127.0.0.1 >nul
goto wait_health

:started
echo.
echo [DONE] Development services are starting in separate windows.
echo        Frontend: http://localhost:%FRONTEND_PORT%
echo        Backend:  http://localhost:%BACKEND_PORT%
echo        Close the two command windows to stop the services.

if "%OPEN_BROWSER%"=="1" start "" "http://localhost:%FRONTEND_PORT%/"

echo.
echo Press any key to close this launcher window...
pause >nul
exit /b 0

:pick_backend_port
call :port_is_free 8080
if not errorlevel 1 (
  set "BACKEND_PORT=8080"
  exit /b 0
)
call :port_is_free 18080
if not errorlevel 1 (
  set "BACKEND_PORT=18080"
  exit /b 0
)
set "P=18081"
:scan_backend
call :port_is_free %P%
if not errorlevel 1 (
  set "BACKEND_PORT=%P%"
  exit /b 0
)
set /a P+=1
if %P% LEQ 18099 goto scan_backend
echo [ERROR] No free backend port found in 8080 / 18080-18099.
exit /b 1

:pick_frontend_port
set "P=5173"
:scan_frontend
call :port_is_free %P%
if not errorlevel 1 (
  set "FRONTEND_PORT=%P%"
  exit /b 0
)
set /a P+=1
if %P% LEQ 5199 goto scan_frontend
echo [ERROR] No free frontend port found in 5173-5199.
exit /b 1

:port_is_free
powershell -NoProfile -Command "$p=%1; if (Get-NetTCPConnection -State Listen -LocalPort $p -ErrorAction SilentlyContinue) { exit 1 }; $ok=$true; foreach($a in @([System.Net.IPAddress]::Any,[System.Net.IPAddress]::IPv6Any)){ try { $l=[System.Net.Sockets.TcpListener]::new($a,$p); $l.Start(); $l.Stop() } catch { $ok=$false; break } }; if($ok){ exit 0 } else { exit 1 }" >nul 2>nul
exit /b %errorlevel%

:usage
echo Usage: start-dev.bat [--port N] [--frontend-port N] [--open] [--dry-run]
echo.
echo   --port N            Backend port (default: 8080, fallback 18080+)
echo   --frontend-port N   Vite port (default: first free port from 5173)
echo   --open              Open the frontend in the default browser after startup
echo   --dry-run           Print the selected ports and commands without starting
echo.
echo Starts the backend with the Spring "dev" profile (H2 + mock runtime) and
echo the Vite dev server. It does not build or start Docker images.
exit /b 0

:usage_error
echo.
call :usage
exit /b 2
