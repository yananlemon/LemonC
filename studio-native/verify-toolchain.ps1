# Seed once using the Java toolchain, then rebuild both components twice in Lemon.
[CmdletBinding()]
param([string]$Java = 'java')
$ErrorActionPreference = 'Stop'
$target = Join-Path $PSScriptRoot '../target'
$jar = Join-Path $target 'LemonC-0.1-beta-jar-with-dependencies.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Run mvn package first' }
$dir = (New-Item -ItemType Directory -Path (Join-Path $target ('toolchain-' + [guid]::NewGuid().ToString('N')))).FullName
$front = Join-Path $PSScriptRoot 'GenerateIR.lemon'
$back = Join-Path $PSScriptRoot 'EmitLbc.lemon'
$seed = @('-Xmx768m', '-cp', $jar, 'site.ilemon.bootstrap.Bootstrap')
$cli = @('-Xmx768m', '-cp', $jar, 'site.ilemon.bootstrap.LemonToolchain')
Write-Output "Artifacts $dir"
& $Java @seed $front $front --lbc "$dir/front0.lbc"
if ($LASTEXITCODE) { throw 'Frontend seed failed' }
& $Java @seed "$dir/front0.lbc" $back --lbc "$dir/back0.lbc"
if ($LASTEXITCODE) { throw 'Backend seed failed' }
foreach ($stage in 1,2) {
    $previous = $stage - 1
    foreach ($part in 'front','back') {
        $source = if ($part -eq 'front') { $front } else { $back }
        & $Java @cli "$dir/front$previous.lbc" "$dir/back$previous.lbc" $source "$dir/$part$stage.lbc"
        if ($LASTEXITCODE) { throw "Failed to compile $part at stage $stage" }
    }
}
foreach ($part in 'front','back') {
    $hash = (Get-FileHash -LiteralPath "$dir/${part}1.lbc" -Algorithm SHA256).Hash
    if ($hash -ne (Get-FileHash -LiteralPath "$dir/${part}2.lbc" -Algorithm SHA256).Hash) { throw "Mismatch in $part" }
    Write-Output "$part SHA-256 $hash"
}
& $Java @cli "$dir/front2.lbc" "$dir/back2.lbc" (Join-Path $PSScriptRoot '../examples/Fib.lemon') --run
if ($LASTEXITCODE) { throw 'Stage 2 failed to run Fib.lemon' }
