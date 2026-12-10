$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
if (-not (Get-Command jpackage -ErrorAction SilentlyContinue)) { throw "jpackage is not available. Install a JDK 21+ and verify PATH." }
$brand = Get-Content (Join-Path $root "src/main/java/io/jinit/Brand.java") -Raw
$match = [regex]::Match($brand, 'VERSION\s*=\s*"([^"]+)"')
if (-not $match.Success) { throw "Could not read JInit version from Brand.java." }
$version = $match.Groups[1].Value
$appVersion = ($version -split "-")[0]
$jar = Join-Path $root "dist/jinit.jar"
if (-not (Test-Path $jar)) { & (Join-Path $PSScriptRoot "build.ps1") }
$packageRoot = Join-Path $root "build/windows-package"
$inputRoot = Join-Path $root "build/windows-input"
$dist = Join-Path $root "dist"
if (Test-Path $packageRoot) { Remove-Item $packageRoot -Recurse -Force }
if (Test-Path $inputRoot) { Remove-Item $inputRoot -Recurse -Force }
New-Item -ItemType Directory -Force -Path $packageRoot, $inputRoot, $dist | Out-Null
Copy-Item $jar $inputRoot
& jpackage --type app-image --name jinit --app-version $appVersion --input $inputRoot --main-jar jinit.jar --dest $packageRoot --java-options "-Dfile.encoding=UTF-8" --win-console --vendor "JInit" --description "Secure Spring Boot project initializer"
if ($LASTEXITCODE -ne 0) { throw "jpackage failed with exit code $LASTEXITCODE" }
$appImage = Join-Path $packageRoot "jinit"
if (-not (Test-Path (Join-Path $appImage "jinit.exe"))) { throw "Windows app image has no jinit.exe." }
Copy-Item (Join-Path $root "README.md") $appImage -Force
Copy-Item (Join-Path $root "README.en.md") $appImage -Force
Copy-Item (Join-Path $root "LICENSE") $appImage -Force
Copy-Item (Join-Path $PSScriptRoot "update.ps1") $appImage -Force
$archive = Join-Path $dist "jinit-$version-windows-x64.zip"
if (Test-Path $archive) { Remove-Item $archive -Force }
Compress-Archive -Path (Join-Path $appImage "*") -DestinationPath $archive -CompressionLevel Optimal
$check = Join-Path $root "build/windows-package-check"
if (Test-Path $check) { Remove-Item $check -Recurse -Force }
New-Item -ItemType Directory -Force -Path $check | Out-Null
Expand-Archive -Path $archive -DestinationPath $check -Force
$exe = Join-Path $check "jinit.exe"
if (-not (Test-Path $exe)) { throw "Windows archive extraction did not contain jinit.exe." }
$output = & $exe --version 2>&1
if ($LASTEXITCODE -ne 0 -or ($output -join " ") -notmatch "jinit $version") { throw "Packaged Windows launcher failed --version: $($output -join ' ')" }
Write-Host "Windows package verified: $archive"
Get-Item $archive | Select-Object Name, Length
