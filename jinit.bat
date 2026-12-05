@echo off
set ROOT=%~dp0
if not exist "%ROOT%dist\jinit.jar" (
  echo jinit.jar nao encontrado. No Windows, compila com JDK 21 usando scripts/build.sh em WSL ou Git Bash.
  exit /b 1
)
java -jar "%ROOT%dist\jinit.jar" %*
