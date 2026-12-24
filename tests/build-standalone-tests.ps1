$ErrorActionPreference = 'Stop'
$testRoot = [System.IO.Path]::GetFullPath($PSScriptRoot)
$projectRoot = [System.IO.Path]::GetFullPath((Join-Path $testRoot '..'))
$output = [System.IO.Path]::GetFullPath((Join-Path $testRoot 'build-standalone'))
$androidJar = Join-Path $env:ANDROID_HOME 'platforms\android-35\android.jar'
$bt = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0'
$jdk = $env:JAVA_HOME
$productionClasses = Join-Path $projectRoot 'build\classes'
$compiledResources = Join-Path $projectRoot 'build\compiled-res.zip'
$productionR = Join-Path $projectRoot 'build\generated\io\github\shekoc36\momentlight\R.java'
$key = Join-Path $projectRoot 'build\debug.keystore'
foreach ($required in @($androidJar,$compiledResources,$productionR,$key,"$productionClasses\io\github\shekoc36\momentlight\ReminderReceiver.class")) {
    if (!(Test-Path -LiteralPath $required)) { throw "Build the production APK first; missing $required" }
}
if (!$output.StartsWith($testRoot + [System.IO.Path]::DirectorySeparatorChar) -or [System.IO.Path]::GetFileName($output) -ne 'build-standalone') { throw 'Unexpected standalone output path' }
if (Test-Path -LiteralPath $output) { Remove-Item -LiteralPath $output -Recurse -Force }
New-Item -ItemType Directory -Force -Path $output,"$output\classes","$output\dex","$output\generated" | Out-Null
& "$bt\aapt2.exe" link -o "$output\base.apk" -I $androidJar --manifest "$testRoot\standalone-manifest.xml" --min-sdk-version 26 --target-sdk-version 35 --java "$output\generated" --custom-package io.github.shekoc36.momentlight --auto-add-overlay -R $compiledResources
if ($LASTEXITCODE) { throw 'Standalone resource link failed' }
$originalR = [System.IO.File]::ReadAllText($productionR) -replace '\s',''
$isolatedR = [System.IO.File]::ReadAllText("$output\generated\io\github\shekoc36\momentlight\R.java") -replace '\s',''
if ($originalR -cne $isolatedR) { throw 'Standalone resource IDs differ from production R; rebuild without changing resource order' }
$testSources = Get-ChildItem -LiteralPath "$testRoot\src" -Recurse -Filter *.java | ForEach-Object FullName
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 17 -cp "$androidJar;$productionClasses" -d "$output\classes" $testSources
if ($LASTEXITCODE) { throw 'Standalone test compilation failed; rebuild production classes with latest API' }
& "$jdk\bin\jar.exe" cf "$output\tests.jar" -C "$output\classes" .
if ($LASTEXITCODE) { throw 'Test class archive failed' }
& "$bt\d8.bat" --min-api 26 --lib $androidJar --output "$output\dex" "$projectRoot\build\app-classes.jar" "$output\tests.jar"
if ($LASTEXITCODE) { throw 'Standalone combined dex failed' }
Copy-Item -LiteralPath "$output\base.apk" -Destination "$output\unsigned.apk"
& "$jdk\bin\jar.exe" uf "$output\unsigned.apk" -C "$output\dex" classes.dex
if ($LASTEXITCODE) { throw 'Standalone APK assembly failed' }
& "$bt\zipalign.exe" -f 4 "$output\unsigned.apk" "$output\aligned.apk"
if ($LASTEXITCODE) { throw 'Standalone APK alignment failed' }
& "$bt\apksigner.bat" sign --ks $key --ks-pass pass:android --key-pass pass:android --out "$output\Capsule-standalone-tests.apk" "$output\aligned.apk"
if ($LASTEXITCODE) { throw 'Standalone APK signing failed' }
& "$bt\apksigner.bat" verify "$output\Capsule-standalone-tests.apk"
if ($LASTEXITCODE) { throw 'Standalone APK signature verification failed' }
Write-Host "Built $output\Capsule-standalone-tests.apk (targets io.github.shekoc36.momentlight.tests only)"
