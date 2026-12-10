$ErrorActionPreference = "Stop"
$owner = "BleyneAlviza"
$repository = "Jinit"
$api = "https://api.github.com/repos/$owner/$repository/releases/latest"
$headers = @{ Accept = "application/vnd.github+json" }
if ($env:JINIT_GITHUB_TOKEN) { $headers.Authorization = "Bearer $env:JINIT_GITHUB_TOKEN" }

try {
    $release = Invoke-RestMethod -Uri $api -Headers $headers -Method Get
} catch {
    throw "Could not read the latest GitHub release. For a private repository set JINIT_GITHUB_TOKEN with read access."
}
$version = ([string]$release.tag_name) -replace '^v', ''
$archiveName = "jinit-$version-windows-x64.zip"
$archiveAsset = $release.assets | Where-Object { $_.name -eq $archiveName } | Select-Object -First 1
$checksumAsset = $release.assets | Where-Object { $_.name -eq "SHA256SUMS.txt" } | Select-Object -First 1
if (-not $archiveAsset -or -not $checksumAsset) { throw "The GitHub release does not contain the Windows package and SHA256SUMS.txt." }

$temp = Join-Path ([IO.Path]::GetTempPath()) ("jinit-install-" + [guid]::NewGuid().ToString("N"))
$installRoot = Join-Path $env:LOCALAPPDATA "Programs/JInit"
$appDir = Join-Path $installRoot "app"
$binDir = Join-Path $installRoot "bin"
New-Item -ItemType Directory -Force -Path $temp | Out-Null
try {
    $archivePath = Join-Path $temp $archiveName
    $checksumsPath = Join-Path $temp "SHA256SUMS.txt"
    Invoke-WebRequest -Uri $archiveAsset.browser_download_url -Headers $headers -OutFile $archivePath
    Invoke-WebRequest -Uri $checksumAsset.browser_download_url -Headers $headers -OutFile $checksumsPath
    $sumLine = Get-Content $checksumsPath | Where-Object { $_ -match "\s\*?$([regex]::Escape($archiveName))$" } | Select-Object -First 1
    if (-not $sumLine) { throw "The archive checksum is missing from SHA256SUMS.txt." }
    $expected = ($sumLine -split "\s+")[0].ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $archivePath).Hash.ToLowerInvariant()
    if ($expected -ne $actual) { throw "SHA-256 verification failed. Installation was cancelled." }

    $extract = Join-Path $temp "extract"
    Expand-Archive -LiteralPath $archivePath -DestinationPath $extract -Force
    if (-not (Test-Path (Join-Path $extract "jinit.exe")) -or -not (Test-Path (Join-Path $extract "update.ps1"))) {
        throw "The downloaded package is invalid or has no update support."
    }
    $output = & (Join-Path $extract "jinit.exe") --version 2>&1
    if ($LASTEXITCODE -ne 0 -or ($output -join " ") -notmatch "jinit $([regex]::Escape($version))") {
        throw "The executable version does not match the GitHub release."
    }

    New-Item -ItemType Directory -Force -Path $binDir | Out-Null
    $staging = Join-Path $installRoot "app.new"
    $backup = Join-Path $installRoot "app.old"
    if (Test-Path $staging) { Remove-Item $staging -Recurse -Force }
    if (Test-Path $backup) { Remove-Item $backup -Recurse -Force }
    Copy-Item -Path (Join-Path $extract "*") -Destination $staging -Recurse -Force
    if (Test-Path $appDir) { Move-Item $appDir $backup }
    try {
        Move-Item $staging $appDir
    } catch {
        if (Test-Path $backup) { Move-Item $backup $appDir }
        throw
    }
    if (Test-Path $backup) { Remove-Item $backup -Recurse -Force }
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
[Environment]::SetEnvironmentVariable("Path", ((@($parts) + $binDir) -join ";"), "User")
if (($env:Path -split ";") -notcontains $binDir) { $env:Path = "$binDir;$env:Path" }
& (Join-Path $appDir "jinit.exe") --version
if ($LASTEXITCODE -ne 0) { throw "Installed JInit failed its version check." }
Write-Host "JInit $version installed. Open a new terminal and run: jinit --version"
Write-Host "Future updates: jinit update"
