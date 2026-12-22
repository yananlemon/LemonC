# Assemble the native-only edition from the built desktop application and native toolchain.
[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$target=Join-Path $PSScriptRoot '../target'
$full=Join-Path $target 'LemonStudio'
$cli=Join-Path $target 'LemonCLI'
$lite=Join-Path $target 'LemonStudioNative'
if (Test-Path "$lite/runtime") { throw 'Refusing to mix Java and native distributions' }
foreach ($dest in $full,$lite) {
    $native=New-Item -ItemType Directory -Force -Path "$dest/native"
    foreach ($file in 'lemon.exe','front.lbc','back.lbc') {
        Copy-Item -LiteralPath "$cli/$file" -Destination $native.FullName -Force
    }
}
foreach ($name in 'LemonStudio.exe','Orbit.lemon','examples','platforms','styles','iconengines','imageformats') {
    Copy-Item -LiteralPath "$full/$name" -Destination $lite -Force -Recurse
}
Get-ChildItem -Path "$full/*.dll" -Exclude 'opengl32sw.dll','D3Dcompiler_47.dll' | Copy-Item -Destination $lite -Force
$files = Get-ChildItem $lite | Where-Object { $_.Name -in @('LemonStudio.exe','Orbit.lemon','examples','platforms','styles','iconengines','imageformats','native') -or $_.Extension -eq '.dll' }
Compress-Archive -LiteralPath $files.FullName -DestinationPath "$target/LemonStudioNative-win64.zip" -Force
