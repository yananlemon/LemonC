# Build two generations in a fresh directory and retain both for inspection.
[CmdletBinding()]
param([string]$Java = 'java')
$ErrorActionPreference = 'Stop'
$target = Join-Path $PSScriptRoot '../target'
$jar = Join-Path $target 'LemonC-0.1-beta-jar-with-dependencies.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Run mvn package first' }
$source = Join-Path $PSScriptRoot 'GenerateIR.lemon'
$work = New-Item -ItemType Directory -Path (Join-Path $target ('bootstrap-' + [guid]::NewGuid().ToString('N')))
$cli = @('-Xmx768m', '-cp', $jar, 'site.ilemon.bootstrap.Bootstrap')
$first = Join-Path $work.FullName 'stage1.lbc'
$second = Join-Path $work.FullName 'stage2.lbc'
& $Java @cli $source $source --lbc $first
if ($LASTEXITCODE -ne 0) { throw 'Stage 1 failed' }
& $Java @cli $first $source --lbc $second
if ($LASTEXITCODE -ne 0) { throw 'Stage 2 failed' }
$hash = (Get-FileHash -LiteralPath $first -Algorithm SHA256).Hash
if ($hash -ne (Get-FileHash -LiteralPath $second -Algorithm SHA256).Hash) { throw "Bootstrap mismatch in $work" }
Write-Output "SHA-256 $hash"
Write-Output "Compiler $second"
& $Java @cli $second (Join-Path $PSScriptRoot '../examples/Fib.lemon') --run
if ($LASTEXITCODE -ne 0) { throw 'Stage 2 failed to run Fib.lemon' }
