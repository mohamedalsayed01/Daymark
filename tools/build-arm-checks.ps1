# Optional offline check for the pinned AGP and NDK. Run build.ps1 first.
[CmdletBinding()]
param([string]$SdkPath)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$project = Split-Path -Parent $PSScriptRoot
if (-not $SdkPath) {
    $local = Join-Path (Split-Path -Parent $project) '.work/sdk'
    $SdkPath = if (Test-Path -LiteralPath $local) { $local } else { $env:ANDROID_HOME }
}
if (-not $SdkPath) { throw 'Pass -SdkPath or set ANDROID_HOME.' }
$compiler = Join-Path $SdkPath 'ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe'
if (-not (Test-Path -LiteralPath $compiler)) { throw 'NDK 28.2.13676358 is required.' }

$targets = [ordered]@{
    'arm64-v8a' = 'aarch64-linux-android30'
    'armeabi-v7a' = 'armv7a-linux-androideabi30'
}
$build = Join-Path $project 'app/.cxx/RelWithDebInfo'
$output = Join-Path $project 'app/build/arm-checks'
[IO.Directory]::CreateDirectory($output) | Out-Null
$prior = [Environment]::GetEnvironmentVariable('TEMP', 'Process')
try {
    $env:TEMP = $output
    foreach ($abi in $targets.Keys) {
        $roots = @(Get-ChildItem -LiteralPath $build -Directory | ForEach-Object {
            $dir = Join-Path $_.FullName $abi
            if (Test-Path -LiteralPath "$dir/CMakeFiles/daymark.dir/daymark.cpp.o") { $dir }
        })
        if ($roots.Count -ne 1) { throw "Expected a single release build for $abi. Run build.ps1 in a clean tree." }
        $dir = $roots[0]
        $libraries = @(
            "$dir/upstream/src/libllama.a",
            "$dir/upstream/ggml/src/libggml.a",
            "$dir/upstream/ggml/src/libggml-cpu.a",
            "$dir/upstream/ggml/src/libggml-base.a"
        )
        $binary = Join-Path $output "smoke-$abi"
        $options = @("--target=$($targets[$abi])", '-std=c++17', '-O2', '-Wall', '-Wextra', '-Werror',
                     '-static', '-fPIE', '-fuse-ld=lld', '-Wl,--gc-sections', '-Wl,--threads=1', '-s')
        & $compiler @options "$PSScriptRoot/arm_smoke.cpp" "$dir/CMakeFiles/daymark.dir/daymark.cpp.o" @libraries -pthread -lm -ldl -latomic -o $binary
        if ($LASTEXITCODE -ne 0) { throw "Could not link $abi smoke test" }
        Write-Output "Created $binary"
    }
} finally {
    if ($null -eq $prior) { $prior = [NullString]::Value }
    [Environment]::SetEnvironmentVariable('TEMP', $prior, 'Process')
}
