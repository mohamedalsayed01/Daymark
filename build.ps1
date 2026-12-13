# Run from PowerShell 5.1 or 7. Tool settings apply only to this invocation.
[CmdletBinding()]
param(
    [switch]$Offline,
    [switch]$Wear3Emulator,
    [string]$SdkPath,
    [string]$WorkPath
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (-not $WorkPath) {
    $local = Join-Path (Split-Path -Parent $PSScriptRoot) '.work'
    if (Test-Path -LiteralPath (Join-Path $local 'sdk')) {
        $WorkPath = $local
    } else {
        $WorkPath = Join-Path $PSScriptRoot '.work'
    }
}
$WorkPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($WorkPath)

if (-not $SdkPath) {
    $SdkPath = Join-Path $WorkPath 'sdk'
    if (-not (Test-Path -LiteralPath $SdkPath)) {
        $SdkPath = $env:ANDROID_HOME
    }
}
if (-not $SdkPath) { throw 'Pass -SdkPath or set ANDROID_HOME.' }
$SdkPath = (Resolve-Path -LiteralPath $SdkPath).Path
$tools = Join-Path $SdkPath 'build-tools/35.0.0'
foreach ($component in @('platforms/android-36/android.jar', 'build-tools/35.0.0/aapt2.exe',
        'cmake/3.22.1/bin/cmake.exe', 'ndk/28.2.13676358/source.properties')) {
    if (-not (Test-Path -LiteralPath (Join-Path $SdkPath $component))) {
        throw "Missing $component in the Android SDK. See README.md."
    }
}

$jdk = $env:JAVA_HOME
if (-not $jdk) {
    $jdk = Split-Path -Parent (Split-Path -Parent (Get-Command javac.exe).Source)
}
if (-not (Test-Path -LiteralPath (Join-Path $jdk 'bin/javac.exe'))) {
    throw 'Set JAVA_HOME to a JDK 21 installation.'
}
$temporary = Join-Path $WorkPath 'tmp'
$environment = @{
    JAVA_HOME = $jdk
    JAVA_TOOL_OPTIONS = "-Duser.home=""$WorkPath"" -Djava.io.tmpdir=""$temporary"" -XX:ActiveProcessorCount=3 -XX:-UsePerfData"
    ANDROID_HOME = $SdkPath
    ANDROID_SDK_ROOT = $SdkPath
    ANDROID_USER_HOME = (Join-Path $WorkPath 'android')
    # PowerShell 7.5+ converts $null to an empty string in this .NET call.
    # AGP treats even an empty legacy variable as a second preferences path.
    ANDROID_PREFS_ROOT = [NullString]::Value
    GRADLE_USER_HOME = (Join-Path $WorkPath 'gradle')
    TEMP = $temporary
    TMP = $temporary
    TMPDIR = $temporary
    PYTHONDONTWRITEBYTECODE = '1'
    PYTHONUTF8 = '1'
    PYTHON_MANAGER_AUTOMATIC_INSTALL = 'false'
}
$prior = @{}
Push-Location -LiteralPath $PSScriptRoot
try {
    foreach ($key in $environment.Keys) {
        $prior[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        if ($null -eq $prior[$key]) {
            $prior[$key] = [NullString]::Value
        }
        [Environment]::SetEnvironmentVariable($key, $environment[$key], 'Process')
    }
    [IO.Directory]::CreateDirectory($temporary) | Out-Null
    [IO.Directory]::CreateDirectory($env:ANDROID_USER_HOME) | Out-Null
    $prepareArgs = @('-B', 'tools/prepare.py', '--cache', (Join-Path $WorkPath 'downloads'))
    $buildArgs = @('--console=plain', '--max-workers=2', '--no-daemon', '--warning-mode', 'all',
                   ':app:testDebugUnitTest', ':app:lintDebug', ':app:lintSideload',
                   ':app:lintRelease', ':app:assembleDebug',
                   ':app:assembleDebugAndroidTest', ':app:assembleSideload', ':app:assembleRelease')
    if ($Offline) {
        $prepareArgs += '--offline'
        $buildArgs += '--offline'
        $dists = Join-Path $env:GRADLE_USER_HOME 'wrapper/dists/gradle-8.14.9-bin'
        if (-not (Test-Path -Path "$dists/*/gradle-8.14.9-bin.zip.ok") -or
            -not (Test-Path -Path "$dists/*/gradle-8.14.9/bin/gradle.bat")) {
            throw 'The Gradle wrapper distribution has not been cached. Run an online build first.'
        }
    }
    if ($Wear3Emulator) {
        $buildArgs += '-PincludeWear3Emulator'
    }
    & python.exe -B -m unittest discover -s tools
    if ($LASTEXITCODE -ne 0) { throw 'Tool tests failed.' }
    & python.exe @prepareArgs
    if ($LASTEXITCODE -ne 0) { throw 'Could not prepare pinned inputs.' }
    & .\gradlew.bat @buildArgs
    if ($LASTEXITCODE -ne 0) { throw 'Gradle failed.' }
    $apk = Join-Path $PSScriptRoot 'app/build/outputs/apk/sideload/app-sideload.apk'
    & (Join-Path $tools 'apksigner.bat') verify --verbose $apk
    if ($LASTEXITCODE -ne 0) { throw 'Invalid APK signature.' }
    & (Join-Path $tools 'zipalign.exe') -c -P 16 4 $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment failed.' }
    $verifyArgs = @('-B', 'tools/check_apk.py', $apk)
    if ($Wear3Emulator) { $verifyArgs += '--wear3-emulator' }
    & python.exe @verifyArgs
    if ($LASTEXITCODE -ne 0) { throw 'APK verification failed.' }
    Write-Output "Ready to install $apk"
} finally {
    foreach ($key in $prior.Keys) {
        [Environment]::SetEnvironmentVariable($key, $prior[$key], 'Process')
    }
    Pop-Location
}
