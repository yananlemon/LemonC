$ErrorActionPreference='Stop'
$target=Join-Path $PSScriptRoot '../target'
$zip=Join-Path $target 'LemonStudioNative-win64.zip'
$testDir=Join-Path $target ("原生 Studio "+[guid]::NewGuid().ToString('N'))
Expand-Archive -LiteralPath $zip -DestinationPath $testDir
$files=Get-ChildItem -LiteralPath $testDir -File -Recurse
if ($files | Where-Object { $_.Extension -eq '.jar' -or $_.Name -in 'java.exe','javaw.exe','jvm.dll','test.log' }) {
    throw 'Unexpected files in native package'
}
$pathBefore=$env:PATH
$javaBefore=$env:JAVA_HOME
try {
    $env:PATH="$env:SystemRoot\System32;$env:SystemRoot"
    $env:JAVA_HOME=$null
    $process=Start-Process -FilePath "$testDir/LemonStudio.exe" -ArgumentList '--test','--test-native' -WindowStyle Hidden -Wait -PassThru
    if ($process.ExitCode -ne 0) { throw "Native Studio failed ($($process.ExitCode)) in $testDir" }
    Write-Output "Native Studio passed, unpacked bytes: $(($files | Measure-Object Length -Sum).Sum)"
} finally {
    $env:PATH=$pathBefore
    $env:JAVA_HOME=$javaBefore
}
