$ErrorActionPreference = 'Stop'
$testRoot = [System.IO.Path]::GetFullPath($PSScriptRoot)
$projectRoot = [System.IO.Path]::GetFullPath((Join-Path $testRoot '..'))
$output = Join-Path $testRoot 'build-policy'
$jdk = $env:JAVA_HOME
if (!(Test-Path -LiteralPath "$jdk\bin\javac.exe")) { throw 'JAVA_HOME must point to a JDK' }
New-Item -ItemType Directory -Force -Path $output | Out-Null
$sources = @(
    (Join-Path $projectRoot 'src\io\github\shekoc36\momentlight\ReminderPolicy.java'),
    (Join-Path $projectRoot 'src\io\github\shekoc36\momentlight\QuietHours.java'),
    (Join-Path $testRoot 'src\io\github\shekoc36\momentlight\ReminderPolicyChecks.java')
)
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 17 -d $output $sources
if ($LASTEXITCODE) { throw 'Pure reminder-policy compilation failed' }
& "$jdk\bin\java.exe" -cp $output io.github.shekoc36.momentlight.ReminderPolicyChecks
if ($LASTEXITCODE) { throw 'Pure reminder-policy checks failed' }
