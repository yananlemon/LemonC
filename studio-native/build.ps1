param($Qt='E:\Qt\6.10.0\mingw_64',$Tools='E:\Qt\Tools',$Jdk='D:\software\jdk-21')
$ErrorActionPreference='Stop'
Set-Location "$PSScriptRoot\.."
$env:PATH="$Qt\bin;$Tools\mingw1310_64\bin;$Tools\Ninja;$Jdk\bin;$env:PATH"
function run($exe){ & $exe @args; if($LASTEXITCODE){ throw "$exe failed $LASTEXITCODE" } }
$b="$pwd\target\native-build"
$out="$pwd\target\LemonStudio"
mkdir -Force $out,"$b\classes" | Out-Null
$env:TEMP=$env:TMP=$env:TMPDIR=$b
run cmake "-DCMAKE_CXX_FLAGS=-save-temps=obj" -S studio-native -B $b -G Ninja "-DCMAKE_PREFIX_PATH=$Qt" -DCMAKE_BUILD_TYPE=Release
$jasmin=(Resolve-Path jars/maven-repo/com/jasmin/jasmin/1.0/jasmin-1.0.jar).Path
$src=(Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
run javac -encoding UTF-8 -cp $jasmin -d "$b\classes" @src studio-native/Bridge.java
run jar cf "$out\engine.jar" -C "$b\classes" .
Copy-Item $jasmin "$out\jasmin.jar"
if(!(Test-Path "$out\runtime\bin\java.exe")){
 run jlink --add-modules 'java.base,java.desktop,jdk.httpserver,java.logging,java.management,jdk.unsupported' --strip-debug --no-header-files --no-man-pages --output "$out\runtime"
}
Copy-Item examples "$out" -Recurse -Force
Copy-Item studio-native/GenerateIR.lemon "$out/examples"
Copy-Item studio-native/Semantic.lemon "$out/examples"
Copy-Item studio-native/Parser.lemon "$out/examples"
Copy-Item studio-native/Lexer.lemon "$out/examples"
Copy-Item studio-native/Flow.lemon "$out/examples"
Copy-Item studio-native/Students.lemon "$out/examples"
Copy-Item studio-native/Matrix.lemon "$out/examples"
Copy-Item studio-native/Greeting.lemon "$out/examples"
Copy-Item studio-native/InputSort.lemon "$out/examples"
Copy-Item studio-native/Orbit.lemon $out
run cmake --build $b
Copy-Item "$b\LemonStudio.exe" $out
run windeployqt --release --no-translations "$out\LemonStudio.exe"
Write-Output "$out\LemonStudio.exe"
