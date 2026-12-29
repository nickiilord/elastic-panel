@echo off
setlocal
set "ROOT=%~dp0"
cd /d "%ROOT%"
set "JAVA_HOME=%ROOT%.tools\jdk\jdk-27.0.1.1+4"
if not exist "%JAVA_HOME%\bin\java.exe" (
  echo [elastic-panel] JDK 27 not found at "%JAVA_HOME%".
  echo Run scripts\setup-tools.ps1 first, or install JDK 27 and set JAVA_HOME.
  exit /b 1
)
set "PATH=%JAVA_HOME%\bin;%PATH%"
call "%ROOT%.tools\apache-maven-3.9.16\bin\mvn.cmd" -B -ntp clean package %*
endlocal
