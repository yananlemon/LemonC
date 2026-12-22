# Run the Lemon-written analyzer on a source file. The input is data, never executed.
[CmdletBinding()]
param(
    [Parameter(Mandatory,Position=0)][string]$Source,
    [string]$Java = 'java'
)
$ErrorActionPreference = 'Stop'
$inputFile = Get-Item -LiteralPath $Source
if ($inputFile.PSIsContainer -or $inputFile.Extension -ne '.lemon') { throw 'Expected a .lemon source file' }
$jar = Join-Path $PSScriptRoot '../target/LemonC-0.1-beta-jar-with-dependencies.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Build LemonC first with mvn package' }
$exe = (Get-Command $Java -CommandType Application | Select-Object -First 1).Source
$base = [IO.Path]::GetTempPath()
$work = New-Item -ItemType Directory -Path (Join-Path $base ('LemonCheck-' + [guid]::NewGuid().ToString('N')))
try {
    Push-Location -LiteralPath $work.FullName
    try {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Semantic.lemon') -Destination 'Semantic.lemon'
        & $exe -jar $jar Semantic.lemon
        if ($LASTEXITCODE -ne 0) { throw 'Could not compile Semantic.lemon' }
        Copy-Item -LiteralPath $inputFile.FullName -Destination 'Semantic.lemon' -Force
        $result = & $exe -cp target/lemonc Semantic
        if ($LASTEXITCODE -ne 0) { throw 'Semantic analyzer execution failed' }
        Write-Output $result
        $ok = $result -like 'SEMANTIC OK *'
    } finally {
        Pop-Location
    }
} finally {
    $resolved = (Resolve-Path -LiteralPath $work.FullName).ProviderPath
    if ($resolved -eq $work.FullName -and $work.Name -match '^LemonCheck-[0-9a-f]{32}$' -and
        $work.Parent.FullName -eq (Get-Item -LiteralPath $base).FullName) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
if (!$ok) { exit 1 }
