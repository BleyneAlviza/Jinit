$ErrorActionPreference = "Stop"
$sourcePath = Join-Path $PSScriptRoot "update.ps1"
$source = Get-Content -LiteralPath $sourcePath -Raw
$tokens = $null
$parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseInput(
    $source, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) {
    throw "Could not parse update.ps1: $($parseErrors[0].Message)"
}
$functionAst = $ast.Find({
    param($node)
    $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and
        $node.Name -eq "Test-JInitDownloadUrl"
}, $true)
if ($null -eq $functionAst) {
    throw "Test-JInitDownloadUrl was not found in update.ps1."
}
Invoke-Expression $functionAst.Extent.Text

$cases = @(
    @{
        Name = "official GitHub release asset"
        Url = "https://github.com/BleyneAlviza/Jinit/releases/download/v1.0.0/jinit-1.0.0-windows-x64.zip"
        Expected = $true
    },
    @{
        Name = "lookalike GitHub hostname"
        Url = "https://github.com.evil.example/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip"
        Expected = $false
    },
    @{
        Name = "userinfo host confusion"
        Url = "https://github.com@evil.example/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip"
        Expected = $false
    },
    @{
        Name = "HTTP is not accepted"
        Url = "http://github.com/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip"
        Expected = $false
    },
    @{
        Name = "unexpected query string"
        Url = "https://github.com/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip?redirect=https://evil.example"
        Expected = $false
    },
    @{
        Name = "unexpected URL fragment"
        Url = "https://github.com/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip#fragment"
        Expected = $false
    },
    @{
        Name = "different repository path"
        Url = "https://github.com/attacker/Other/releases/download/v1.0.0/archive.zip"
        Expected = $false
    },
    @{
        Name = "unexpected HTTPS port"
        Url = "https://github.com:8443/BleyneAlviza/Jinit/releases/download/v1.0.0/archive.zip"
        Expected = $false
    }
)

foreach ($case in $cases) {
    $actual = Test-JInitDownloadUrl $case.Url
    if ($actual -ne $case.Expected) {
        throw "FAIL: $($case.Name) (expected $($case.Expected), got $actual)"
    }
    Write-Host "PASS: $($case.Name)"
}
Write-Host "Windows updater URL validation tests passed."
