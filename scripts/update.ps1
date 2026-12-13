param([switch]$Worker, [string]$InstallRoot)
$ErrorActionPreference = "Stop"

if (-not $Worker) {
    $InstallRoot = $PSScriptRoot
    $workerRoot = Join-Path ([IO.Path]::GetTempPath()) ("jinit-update-" + [guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Force -Path $workerRoot | Out-Null
    $workerScript = Join-Path $workerRoot "update.ps1"
    Copy-Item -LiteralPath $PSCommandPath -Destination $workerScript
    $arguments = '-NoProfile -ExecutionPolicy Bypass -File "' + $workerScript + '" -Worker -InstallRoot "' + $InstallRoot + '"'
    Start-Process -FilePath "powershell.exe" -ArgumentList $arguments -WindowStyle Hidden
    Write-Host "JInit updater started. It will replace the app after this command exits."
    exit 0
}

Start-Sleep -Seconds 2
if ([string]::IsNullOrWhiteSpace($InstallRoot) -or -not (Test-Path $InstallRoot)) {
    throw "The existing JInit installation directory could not be found."
}
$api = "https://api.github.com/repos/BleyneAlviza/Jinit/releases/latest"
$headers = @{ Accept = "application/vnd.github+json" }
if ($env:JINIT_GITHUB_TOKEN) { $headers.Authorization = "Bearer $env:JINIT_GITHUB_TOKEN" }

function Test-JInitDownloadUrl([string]$Url) {
    $parsed = $null
    if ([string]::IsNullOrWhiteSpace($Url) -or
        -not [Uri]::TryCreate($Url, [UriKind]::Absolute, [ref]$parsed)) {
        return $false
    }
    return (
        $parsed.Scheme -ceq "https" -and
        $parsed.Host -ieq "github.com" -and
        $parsed.Port -eq 443 -and
        [string]::IsNullOrEmpty($parsed.UserInfo) -and
        [string]::IsNullOrEmpty($parsed.Query) -and
        [string]::IsNullOrEmpty($parsed.Fragment) -and
        $parsed.AbsolutePath.StartsWith(
            "/BleyneAlviza/Jinit/releases/download/",
            [StringComparison]::OrdinalIgnoreCase)
    )
}
try {
    $release = Invoke-RestMethod -Uri $api -Headers $headers -Method Get
} catch {
    throw "Could not access the latest GitHub release. The repository may be private; set JINIT_GITHUB_TOKEN with read access."
}
$version = ([string]$release.tag_name) -replace '^v', ''
if ($version -notmatch '^\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?$') { throw "Invalid release version tag." }
$currentExe = Join-Path $InstallRoot "jinit.exe"
if (Test-Path $currentExe) {
    $currentOutput = (& $currentExe --version 2>&1 | Out-String)
    if ($currentOutput -match "jinit\s+$([regex]::Escape($version))\b") {
        Write-Host "JInit $version is already installed; nothing to update."
        return
    }
}
$archiveName = "jinit-$version-windows-x64.zip"
$archiveAsset = $release.assets | Where-Object { $_.name -eq $archiveName } | Select-Object -First 1
$checksumAsset = $release.assets | Where-Object { $_.name -eq "SHA256SUMS.txt" } | Select-Object -First 1
if (-not $archiveAsset -or -not $checksumAsset) { throw "The release does not contain the Windows archive and SHA256SUMS.txt." }
$archiveUrl = [string]$archiveAsset.browser_download_url
$checksumUrl = [string]$checksumAsset.browser_download_url
if (-not (Test-JInitDownloadUrl $archiveUrl) -or
    -not (Test-JInitDownloadUrl $checksumUrl)) {
    throw "The release contains a download URL outside the official JInit GitHub release origin."
}

$temp = Join-Path ([IO.Path]::GetTempPath()) ("jinit-update-download-" + [guid]::NewGuid().ToString("N"))
$staging = "$InstallRoot.new"
$backup = "$InstallRoot.old"
New-Item -ItemType Directory -Force -Path $temp | Out-Null
try {
    $archivePath = Join-Path $temp $archiveName
    $checksumsPath = Join-Path $temp "SHA256SUMS.txt"
    Invoke-WebRequest -Uri $archiveUrl -Headers $headers -OutFile $archivePath
    Invoke-WebRequest -Uri $checksumUrl -Headers $headers -OutFile $checksumsPath
    $sumLine = Get-Content $checksumsPath | Where-Object { $_ -match "\s\*?$([regex]::Escape($archiveName))$" } | Select-Object -First 1
    if (-not $sumLine) { throw "The archive checksum is missing from SHA256SUMS.txt." }
    $expected = ($sumLine -split "\s+")[0].ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $archivePath).Hash.ToLowerInvariant()
    if ($expected -ne $actual) { throw "SHA-256 verification failed. Existing installation was not changed." }

    $extract = Join-Path $temp "extract"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zipArchive = [System.IO.Compression.ZipFile]::OpenRead($archivePath)
    try {
        $extractFull = [IO.Path]::GetFullPath($extract)
        foreach ($entry in $zipArchive.Entries) {
            $destination = [IO.Path]::GetFullPath((Join-Path $extractFull $entry.FullName))
            if ($destination -ne $extractFull -and -not $destination.StartsWith($extractFull + [IO.Path]::DirectorySeparatorChar)) {
                throw "Archive entry escapes the destination directory: $($entry.FullName)"
            }
        }
    } finally {
        $zipArchive.Dispose()
    }
    Expand-Archive -LiteralPath $archivePath -DestinationPath $extract -Force
    $newExe = Join-Path $extract "jinit.exe"
    if (-not (Test-Path $newExe)) { throw "The downloaded archive does not contain jinit.exe." }
    $versionOutput = & $newExe --version 2>&1
    if ($LASTEXITCODE -ne 0 -or ($versionOutput -join " ") -notmatch "jinit $([regex]::Escape($version))") {
        throw "The executable version does not match the GitHub release."
    }

    if (Test-Path $staging) { Remove-Item $staging -Recurse -Force }
    if (Test-Path $backup) { Remove-Item $backup -Recurse -Force }
    Copy-Item -Path (Join-Path $extract "*") -Destination $staging -Recurse -Force
    Move-Item -LiteralPath $InstallRoot -Destination $backup
    try {
        Move-Item -LiteralPath $staging -Destination $InstallRoot
    } catch {
        if (Test-Path $InstallRoot) { Remove-Item $InstallRoot -Recurse -Force }
        Move-Item -LiteralPath $backup -Destination $InstallRoot
        throw
    }
    Remove-Item $backup -Recurse -Force
    Write-Host "JInit updated to $version."
    & (Join-Path $InstallRoot "jinit.exe") --version
} finally {
    if (Test-Path $temp) { Remove-Item $temp -Recurse -Force }
}
