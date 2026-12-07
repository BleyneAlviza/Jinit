@echo off
setlocal
set "ROOT=%~dp0.."
if not exist "%ROOT%\dist\jinit.jar" (
  echo [jinit] dist\jinit.jar nao encontrado. Compila primeiro com scripts\build.sh.
  exit /b 1
)
java -Dfile.encoding=UTF-8 -jar "%ROOT%\dist\jinit.jar" %*
exit /b %ERRORLEVEL%
