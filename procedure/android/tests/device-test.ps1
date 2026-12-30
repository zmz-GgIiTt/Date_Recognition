param([string]$Jdk="D:\pycharm\PyCharm 2026.1.4\jbr",[string]$GoldSample,[string[]]$ExtraSamples=@(),[string]$GoldTriple)
$ErrorActionPreference="Stop"
function Check-Exit {if($LASTEXITCODE){throw "Test build failed $LASTEXITCODE"}}
$base=(Resolve-Path "$PSScriptRoot\..\..\..").Path
$key="$base\.signing"
$sdk="$base\.build\sdk"
$jar="$sdk\android-35\android.jar"
$tools="$sdk\android-15"
$w="$base\.build\test-"+[guid]::NewGuid().ToString("N")
New-Item -ItemType Directory -Path "$w\classes","$w\assets","$w\dex" | Out-Null
Copy-Item "$base\procedure\results\workbook-audit\originals\image*.png" -Destination "$w\assets"
$truth=[regex]::Match((Get-Content "$PSScriptRoot\OcrTest.java" -Raw),'labels="([^"]+)"').Groups[1].Value
if($truth.Split(" ").Length -ne 23){throw "Missing labels"}
$times=[regex]::Match((Get-Content "$PSScriptRoot\OcrTest.java" -Raw),'times="([^"]+)"').Groups[1].Value
if($times.Split(" ").Length -ne 23){throw "Missing times"}
Set-Content "$w\assets\times.txt" -Value $times -Encoding ascii
if($GoldSample){Copy-Item -LiteralPath $GoldSample -Destination "$w\assets\gold.jpg"}
if($GoldTriple){Copy-Item -LiteralPath $GoldTriple -Destination "$w\assets\gold3.jpg"}
Set-Content "$w\assets\truth.txt" -Value $truth -Encoding ascii
for($i=0;$i -lt $ExtraSamples.Length;$i++){
    Copy-Item -LiteralPath $ExtraSamples[$i] -Destination "$w\assets\sample-$i.jpg"
}
& "$tools\aapt2.exe" link -I $jar --manifest "$PSScriptRoot\DeviceManifest.xml" -A "$w\assets" -o "$w\app.apk"
Check-Exit
$appClasses=(Get-ChildItem "$base\.build\apk-*" -Directory | Where-Object {Test-Path "$($_.FullName)\app.jar"} | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
& "$Jdk\bin\javac.exe" -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$jar;$tools\core-lambda-stubs.jar" -cp "$sdk\ort\classes.jar;$appClasses\app.jar" -d "$w\classes" "$PSScriptRoot\DeviceTest.java"
Check-Exit
& "$Jdk\bin\java.exe" -cp "$tools\lib\d8.jar" com.android.tools.r8.D8 --min-api 26 --lib $jar --classpath "$appClasses\app.jar" --output "$w\dex" "$w\classes\cn\datecheck\app\DeviceTest.class"
Check-Exit
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z=[IO.Compression.ZipFile]::Open("$w\app.apk",'Update')
try{[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,"$w\dex\classes.dex","classes.dex")|Out-Null}finally{$z.Dispose()}
& "$tools\zipalign.exe" -f 4 "$w\app.apk" "$w\aligned.apk"
Check-Exit
& "$Jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" sign --ks "$key\release.p12" --ks-pass "file:$key\release.pass" --v4-signing-enabled false --out "$base\.build\device-test.apk" "$w\aligned.apk"
Check-Exit
