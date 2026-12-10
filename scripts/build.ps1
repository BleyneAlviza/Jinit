$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$javac = Get-Command javac -ErrorAction SilentlyContinue
$jar = Get-Command jar -ErrorAction SilentlyContinue
$java = Get-Command java -ErrorAction SilentlyContinue
if (-not $javac -or -not $jar -or -not $java) { throw "JDK 21+ is required. Ensure java, javac and jar are available in PATH." }
$classes = Join-Path $root "build/classes"
$dist = Join-Path $root "dist"
New-Item -ItemType Directory -Force -Path $classes, $dist | Out-Null
if (Test-Path $classes) { Get-ChildItem $classes -Force | Remove-Item -Recurse -Force }
$sources = Get-ChildItem (Join-Path $root "src/main/java") -Recurse -Filter "*.java" | Sort-Object FullName
if ($sources.Count -eq 0) { throw "No Java source files found." }
$sourcePaths = @($sources | ForEach-Object { $_.FullName })
& javac --release 21 -encoding UTF-8 -d $classes @sourcePaths
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
$resources = Join-Path $root "src/main/resources"
if (Test-Path $resources) { Copy-Item (Join-Path $resources "*") $classes -Recurse -Force }
$brand = Get-Content (Join-Path $root "src/main/java/io/jinit/Brand.java") -Raw
$match = [regex]::Match($brand, 'VERSION\s*=\s*"([^"]+)"')
if (-not $match.Success) { throw "Could not read JInit version from Brand.java." }
$version = $match.Groups[1].Value
$manifest = Join-Path $root "build/MANIFEST.MF"
@("Manifest-Version: 1.0", "Main-Class: io.jinit.JInit", "Implementation-Title: jinit", "Implementation-Version: $version", "") | Set-Content -Path $manifest -Encoding ascii
$outputJar = Join-Path $dist "jinit.jar"
if (Test-Path $outputJar) { Remove-Item $outputJar -Force }
& jar --create --file $outputJar --manifest $manifest -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Write-Host "Built: $outputJar"
& java '-Dfile.encoding=UTF-8' -jar $outputJar self-test
if ($LASTEXITCODE -ne 0) { throw "JInit offline self-test failed with exit code $LASTEXITCODE" }
