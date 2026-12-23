[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Seed,
    [string]$Compiler = 'g++.exe'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$seedDir = (Resolve-Path -LiteralPath $Seed).Path
$compilerPath = (Get-Command $Compiler -CommandType Application | Select-Object -First 1).Source
$target = Join-Path $root 'target'
$work = (New-Item -ItemType Directory -Force (Join-Path $target 'vm-build')).FullName
$dist = (New-Item -ItemType Directory -Force (Join-Path $target 'LemonCLI')).FullName
$oldPath=$env:PATH
$oldTmp=$env:TMPDIR
try {
    $env:PATH="$(Split-Path $compilerPath -Parent);$oldPath"
    $env:TMPDIR=$work
    & $compilerPath -save-temps=obj -std=c++17 -Os -static -s -municode -Wall -Wextra -ffunction-sections -fdata-sections "-Wl,--gc-sections" "$PSScriptRoot/main.cpp" -o "$work/lemon.exe"
    if ($LASTEXITCODE) { throw 'C++ build failed' }
} finally {
    $env:PATH=$oldPath
    $env:TMPDIR=$oldTmp
}
foreach ($part in 'front','back') {
    $inputPath = Join-Path $seedDir "$part.lbc"
    if (!(Test-Path -LiteralPath $inputPath)) { $inputPath=Join-Path $seedDir "$($part)2.lbc" }
    Copy-Item -LiteralPath $inputPath -Destination "$work/$part.lbc" -Force
}
$check = (New-Item -ItemType Directory (Join-Path $work ([guid]::NewGuid().ToString('N')))).FullName
foreach ($part in 'front','back') {
    $source = if ($part -eq 'front') {'GenerateIR'} else {'EmitLbc'}
    & "$work/lemon.exe" build "$root/studio-native/$source.lemon" "$check/$part.lbc"
    if ($LASTEXITCODE) { throw "Native bootstrap failed for $part" }
    if ((Get-FileHash "$check/$part.lbc").Hash -ne (Get-FileHash "$work/$part.lbc").Hash) {
        throw "Seed mismatch for $part. Rebuild the seed from matching sources."
    }
}
Copy-Item -LiteralPath "$work/lemon.exe","$check/front.lbc","$check/back.lbc" -Destination $dist -Force
Compress-Archive -LiteralPath "$dist/lemon.exe","$dist/front.lbc","$dist/back.lbc" -DestinationPath "$target/LemonCLI-win64.zip" -Force
Get-Item "$dist/lemon.exe","$dist/front.lbc","$dist/back.lbc","$target/LemonCLI-win64.zip" | Select-Object FullName,Length
