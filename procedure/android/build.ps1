param([string]$Jdk="D:\pycharm\PyCharm 2026.1.4\jbr",[switch]$InitKey,[switch]$UpgradeFixture)
$ErrorActionPreference='Stop'
$base=(Resolve-Path "$PSScriptRoot\..\..").Path
$w=Join-Path $base (".build\apk-"+[guid]::NewGuid().ToString("N"))
$sdk="$base\.build\sdk"
$tools="$sdk\android-15"
$jar="$sdk\android-35\android.jar"
$ort="$sdk\ort"
$key="$base\.signing"
$dest="$PSScriptRoot\release\APK"
function Check-Exit { if($LASTEXITCODE) { throw "Build step failed with exit code $LASTEXITCODE" } }
New-Item -ItemType Directory -Force -Path "$w\classes","$w\dex",$dest | Out-Null
$manifest=Get-Content -LiteralPath "$PSScriptRoot\AndroidManifest.xml" -Encoding utf8 -Raw
if($UpgradeFixture){
    $manifest=$manifest -replace 'android:versionCode="\d+"','android:versionCode="1"' -replace 'android:versionName="[^"]+"','android:versionName="upgrade-test"'
    $apk="$base\.build\upgrade-fixture.apk"
}else{
    $v=([xml]$manifest).manifest.versionName
    $apk="$dest\DateCheck-$v.apk"
}
Set-Content -Path "$w\AndroidManifest.xml" -Value $manifest -Encoding utf8
foreach($f in 'det.onnx','rec.onnx','chars.txt','catalog.json'){
    if(!(Test-Path "$PSScriptRoot\assets\$f")){throw "Missing asset $f"}
}
& "$tools\aapt2.exe" compile --dir "$PSScriptRoot\res" -o "$w\res.zip"
Check-Exit
& "$tools\aapt2.exe" link -I $jar --manifest "$w\AndroidManifest.xml" -A "$PSScriptRoot\assets" -o "$w\app.apk" "$w\res.zip"
Check-Exit
$src=(Get-ChildItem "$PSScriptRoot\src" -Recurse -Filter *.java).FullName
& "$Jdk\bin\javac.exe" -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$jar;$tools\core-lambda-stubs.jar" -cp "$ort\classes.jar" -d "$w\classes" $src
Check-Exit
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory("$w\classes","$w\app.jar")
& "$Jdk\bin\java.exe" -cp "$tools\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $jar --output "$w\dex" "$w\app.jar" "$ort\classes.jar"
Check-Exit
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z=[IO.Compression.ZipFile]::Open("$w\app.apk",'Update')
try {
    foreach($file in Get-ChildItem "$w\dex" -Filter '*.dex'){
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,$file.FullName,$file.Name) | Out-Null
    }
    foreach($abi in 'arm64-v8a','armeabi-v7a','x86_64'){
        foreach($file in Get-ChildItem "$ort\jni\$abi" -Filter '*.so'){
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,$file.FullName,"lib/$abi/$($file.Name)") | Out-Null
        }
    }
}finally{$z.Dispose()}
& "$tools\zipalign.exe" -f -P 16 4 "$w\app.apk" "$w\aligned.apk"
Check-Exit
if($InitKey){
    if(Test-Path $key){throw "Signing directory exists. Will not overwrite."}
    New-Item -ItemType Directory $key | Out-Null
    $buf=New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buf)
    [IO.File]::WriteAllText("$key\release.pass",[Convert]::ToBase64String($buf))
    & "$Jdk\bin\keytool.exe" -genkeypair -alias datecheck -keystore "$key\release.p12" -storetype PKCS12 -storepass:file "$key\release.pass" -dname "CN=DateCheck Android" -keyalg RSA -keysize 3072 -validity 12000
    Check-Exit
}
if(!(Test-Path "$key\release.p12")){throw "Restore original signing key. Only use -InitKey for the very first release."}
& "$Jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" sign --ks "$key\release.p12" --ks-key-alias datecheck --ks-pass "file:$key\release.pass" --v4-signing-enabled false --out "$w\signed.apk" "$w\aligned.apk"
Check-Exit
& "$Jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" verify --verbose --print-certs "$w\signed.apk"
Check-Exit
Copy-Item -LiteralPath "$w\signed.apk" -Destination $apk -Force
Get-FileHash -LiteralPath $apk -Algorithm SHA256
