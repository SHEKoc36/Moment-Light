param([ValidateSet('Debug','Release')][string]$Configuration = 'Debug')
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$sdk = $env:ANDROID_HOME
$jdk = $env:JAVA_HOME
if (!(Test-Path "$sdk\platforms\android-35\android.jar")) { throw 'Android API 35 SDK missing' }
if (!(Test-Path "$jdk\bin\javac.exe")) { throw 'JDK missing' }
$bt = "$sdk\build-tools\35.0.0"
$buildRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'build'))
foreach ($leaf in @('classes','res','generated')) {
  $compileDir = [System.IO.Path]::GetFullPath((Join-Path $buildRoot $leaf))
  if (!$compileDir.StartsWith($buildRoot + [System.IO.Path]::DirectorySeparatorChar)) { throw 'Unexpected compile output path' }
  if (Test-Path -LiteralPath $compileDir) { Remove-Item -LiteralPath $compileDir -Recurse -Force }
}
New-Item -ItemType Directory -Force build,build\classes,build\res,build\generated | Out-Null
& "$bt\aapt2.exe" compile --dir res -o build\compiled-res.zip
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }
& "$bt\aapt2.exe" link -o build\base.apk -I "$sdk\platforms\android-35\android.jar" --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 35 --java build\generated --auto-add-overlay -R build\compiled-res.zip
if ($LASTEXITCODE) { throw 'aapt2 link failed' }
$sources = Get-ChildItem src,build\generated -Recurse -Filter *.java | ForEach-Object FullName
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 17 -cp "$sdk\platforms\android-35\android.jar" -d build\classes $sources
if ($LASTEXITCODE) { throw 'javac failed' }
# A single archive avoids the Windows batch command length limit on deep paths.
& "$jdk\bin\jar.exe" cf build\app-classes.jar -C build\classes .
if ($LASTEXITCODE) { throw 'Class archive failed' }
& "$bt\d8.bat" --min-api 26 --lib "$sdk\platforms\android-35\android.jar" --output build\res build\app-classes.jar
if ($LASTEXITCODE) { throw 'd8 failed' }
Copy-Item build\base.apk build\unsigned.apk -Force
Push-Location build\res
& "$jdk\bin\jar.exe" uf ..\unsigned.apk classes.dex
Pop-Location
if ($LASTEXITCODE) { throw 'jar failed' }
& "$bt\zipalign.exe" -f 4 build\unsigned.apk build\aligned.apk
if ($LASTEXITCODE) { throw 'zipalign failed' }

if ($Configuration -eq 'Release') {
    $key = $env:MOMENT_KEYSTORE
    if (!$key -or !(Test-Path -LiteralPath $key) -or !$env:MOMENT_STORE_PASS) {
        throw 'Set MOMENT_KEYSTORE and MOMENT_STORE_PASS for release signing.'
    }
    $passwordSource = 'env:MOMENT_STORE_PASS'
} else {
    $key = 'build\debug.keystore'
    $passwordSource = 'pass:android'
    if (!(Test-Path -LiteralPath $key)) {
        & "$jdk\bin\keytool.exe" -genkeypair -keystore $key -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
        if ($LASTEXITCODE) { throw 'Debug key generation failed' }
    }
}
$apkName = "build\Moment-Light-$Configuration.apk"
& "$bt\apksigner.bat" sign --ks $key --ks-pass $passwordSource --key-pass $passwordSource --out $apkName build\aligned.apk
if ($LASTEXITCODE) { throw 'APK signing failed' }
& "$bt\apksigner.bat" verify $apkName
if ($LASTEXITCODE) { throw 'APK signature verification failed' }
Write-Host "Built $apkName"
