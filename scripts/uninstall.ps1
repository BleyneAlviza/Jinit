$ErrorActionPreference = "Stop"
$installRoot = Join-Path $env:LOCALAPPDATA "Programs/JInit"
$binDir = Join-Path $installRoot "bin"
$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
$parts = @($userPath -split ";" | Where-Object { $_ -and $_.TrimEnd([char]92) -ne $binDir.TrimEnd([char]92) })
[Environment]::SetEnvironmentVariable("Path", ($parts -join ";"), "User")
$processParts = @($env:Path -split ";" | Where-Object { $_ -and $_.TrimEnd([char]92) -ne $binDir.TrimEnd([char]92) })
$env:Path = $processParts -join ";"
if (Test-Path $installRoot) { Remove-Item $installRoot -Recurse -Force }
Write-Host "JInit removed from the current Windows user."
