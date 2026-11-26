@echo off
setlocal
cd /d "%~dp0"
set "PEERCONNECT_MAVEN=mvn"
where mvn >nul 2>nul
if %errorlevel% neq 0 (
  if exist "%ProgramFiles%\Apache NetBeans\java\maven\bin\mvn.cmd" (
    set "PEERCONNECT_MAVEN=%ProgramFiles%\Apache NetBeans\java\maven\bin\mvn.cmd"
  ) else (
    echo Maven was not found. Install Maven or run the JavaFX dashboard from your IDE.
    pause
    exit /b 1
  )
)
call "%PEERCONNECT_MAVEN%" compile javafx:run
pause
