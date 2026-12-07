@echo off
setlocal
set "ROOT=%~dp0"
if not exist "%ROOT%dist\jinit.jar" (
  echo [jinit] dist\jinit.jar nao encontrado. Compila com JDK 21+ usando scripts\build.sh em WSL/Git Bash.
  exit /b 1
)
where java >nul 2>nul
if errorlevel 1 (
  echo [jinit] Java nao encontrado no PATH.
  exit /b 127
)
java -Dfile.encoding=UTF-8 -jar "%ROOT%dist\jinit.jar" %*
exit /b %ERRORLEVEL%
