param([switch]$NoBuild)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$brand = Get-Content (Join-Path $root "src/main/java/io/jinit/Brand.java") -Raw
$match = [regex]::Match($brand, 'VERSION\s*=\s*"([^"]+)"')
if (-not $match.Success) { throw "Could not read JInit version from Brand.java." }
$version = $match.Groups[1].Value
$archive = Join-Path $root "dist/jinit-$version-windows-x64.zip"
if (-not (Test-Path $archive)) {
    if ($NoBuild) { throw "Windows package not found: $archive" }
    & (Join-Path $PSScriptRoot "package-windows.ps1")
}
if (-not $env:LOCALAPPDATA) { throw "LOCALAPPDATA is unavailable; use a normal Windows user session." }
$installRoot = Join-Path $env:LOCALAPPDATA "Programs/JInit"
$appDir = Join-Path $installRoot "app"
$binDir = Join-Path $installRoot "bin"
$temp = Join-Path ([IO.Path]::GetTempPath()) ("jinit-install-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $temp, $appDir, $binDir | Out-Null
try {
    Expand-Archive -Path $archive -DestinationPath $temp -Force
    if (-not (Test-Path (Join-Path $temp "jinit.exe"))) { throw "Package is invalid: jinit.exe is missing." }
    Get-ChildItem $appDir -Force -ErrorAction SilentlyContinue | Remove-Item -Recurse -Force
    Copy-Item (Join-Path $temp "*") $appDir -Recurse -Force
} finally {
    if (Test-Path $temp) { Remove-Item $temp -Recurse -Force }
}
$shim = Join-Path $binDir "jinit.cmd"
@(
    "@echo off",
    'if /I "%~1"=="update" (',
    '  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0..\app\update.ps1"',
    '  exit /b %ERRORLEVEL%',
    ')',
    '"%~dp0..\app\jinit.exe" %*',
    "exit /b %ERRORLEVEL%"
) | Set-Content -Path $shim -Encoding ascii
$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
$parts = @($userPath -split ";" | Where-Object { $_ -and $_.TrimEnd([char]92) -ne $binDir.TrimEnd([char]92) })
$newPath = (@($parts) + $binDir) -join ";"
[Environment]::SetEnvironmentVariable("Path", $newPath, "User")
if (($env:Path -split ";") -notcontains $binDir) { $env:Path = "$binDir;$env:Path" }
& (Join-Path $appDir "jinit.exe") --version
if ($LASTEXITCODE -ne 0) { throw "Installed JInit failed its version smoke test." }
Write-Host "Installed for the current Windows user."
Write-Host "Open a new terminal and run: jinit --version"
