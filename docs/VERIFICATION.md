# Daymark verification · 13 December 2026

## Test results

| Suite | Result | What was checked |
| --- | --- | --- |
| Python build tooling | 14 passed | Offline setup, successful cache reuse, corrupt or oversized inputs, archive paths, packaged model, manifest restrictions, JNI exports, alignment, library dependencies and private paths |
| JVM | 48 passed | 22 session and cancellation tests, 11 storage and redirect tests, 9 local tool tests, 6 UTF-8 stream tests |
| Wear OS 3 · API 30 · x86 · 360 × 360 | 21 passed in 70.370 s | Minimum Android version at 1.3× text with the additional 32-bit x86 testing ABI |
| Wear OS 5 · API 34 · x86-64 · 384 × 384 | 21 passed in 35.075 s | Arabic UI at 1.3× text and airplane mode |
| Wear OS 6 · API 36 · x86-64 · 438 × 438 | 21 passed in 37.806 s | Target Android version, fresh app data and no active default network |
| Android lint | Clean | Debug, sideload and release all reported `No issues found.` |

The device suite contains 9 native integration and 12 activity tests. These are **83 distinct tests** across Python, JVM and Android. Runs on other devices repeat the Android suite. The device tests use debug builds. The APK in the delivery folder gets a separate install and manual check. Four additional ARM checks use the [native fixture](#arm-checks).

## Build commands

Run from the Daymark directory. The first two commands exercise the same build launcher on both installed shells. On a new machine read the [setup notes](../README.md) first. The optional third command adds the 32-bit emulator ABI. Re-run a normal build afterward for the standard three ABIs.

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\build.ps1 -Offline
pwsh.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\build.ps1 -Offline
pwsh.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\build.ps1 -Offline -Wear3Emulator
```

The launcher redirects the SDK, Gradle user home, Android preferences and temporary files to its work directory. The build caps Gradle and native compilation at two workers. It disables Python Manager auto-install and removes the legacy Android preferences variable for this process. On this Windows installation, assigning an empty string to that variable caused conflicting Android preferences locations. A restricted-process run also could not open private Python staging directories. Re-running with the normal user token worked with the existing file permissions.

The following commands show the individual checks in the prepared workspace. Run them with the same local environment as `build.ps1`. The explicit Python compilation check and certificate inspection were run in addition to the normal build.

```powershell
$work = (Resolve-Path ..\.work).Path
$tools = Join-Path $work 'sdk\build-tools\35.0.0'
$apk = 'app/build/outputs/apk/sideload/app-sideload.apk'
python.exe -B -m unittest discover -s tools -v
python.exe -X "pycache_prefix=$work/tmp/pycache" -m py_compile tools/prepare.py tools/test_prepare.py tools/check_apk.py tools/test_check_apk.py
python.exe -B tools/prepare.py --cache "$work/downloads" --offline
.\gradlew.bat --console=plain --max-workers=2 --no-daemon --warning-mode all :app:testDebugUnitTest :app:lintDebug :app:lintSideload :app:lintRelease :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleSideload :app:assembleRelease --offline
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
& "$tools/zipalign.exe" -c -P 16 4 $apk
python.exe -B tools/check_apk.py $apk
```

The instrumentation build adds `-PincludeWear3Emulator` when 32-bit x86 is needed, with `--wear3-emulator` for the package checker. The usual debug test APK works on 64-bit emulators without this option. Native compiler diagnostics originally included absolute paths to the checkout. The compiler now maps project, output and NDK paths. A negative control rejected the earlier binary.

Windows PowerShell 5.1 and PowerShell 7 built the final code in separate project directories with the same local caches and development key. All 259 APK entries, including the three native libraries, matched byte for byte. The payload, central directory and v2 signature record matched. Record `0x504b4453` in the signing block differed. Android's build plugin includes [encrypted dependency metadata](https://developer.android.com/build/dependencies#dependencies-info). Check the shipped file against the published checksum. A local rebuild can have a different whole-file hash.

The local Graphify code index only partially parsed the Gradle checksum closure and PowerShell scripts. The executable checks here cover those files. Both shells ran the launcher and Gradle executed the checksum task.

For the archive check, start from the watch folder with an unused `.check` directory name. Verify the checksums before extracting. This reuses the SDK, checked model downloads, development key, Gradle distribution and dependency cache. The checkout itself starts without generated sources or build outputs.

```powershell
Get-Content -LiteralPath SHA256SUMS.txt | ForEach-Object {
    $expected, $file = $_ -split '  ', 2
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash -ne $expected) {
        throw "Checksum mismatch for $file"
    }
}
if (Test-Path -LiteralPath .\.check) { throw 'Use an empty destination.' }
Expand-Archive -LiteralPath .\Daymark-source.zip -DestinationPath .\.check
pwsh.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\.check\Daymark\build.ps1 -Offline -WorkPath .\.work
```

The packaging check also compares every entry with its source before extraction. The host-only Java classes and tests passed an independent JDK 21 compile with `javac.exe -encoding UTF-8 --release 17 -Xlint:all -Werror` and a JUnit 4.13.2 run. The tests cover a read failure after 64 KiB, progress before and after publication, and a byte-by-byte UTF-8 stream cut at every position.

The delivered file is a copy of `sideload/app-sideload.apk`, signed with APK Signature Scheme v2. It is 120,292,077 bytes. Its SHA-256 is `3cc10d2da78f2b1b4e9530ec2c2d2534e8e8719281c8b8da2dbd8ca59451137a`. The certificate SHA-256 is `f2efd619ce000d7957af4fcab693b3e42d3928326e06a8886707fdf84f9554a7`. The public distribution build remains unsigned. The app requests Internet access for optional model installation and permission to send confirmed timer requests. AndroidX adds an app-specific signature permission for its internal receiver.

## Device commands

These commands were scoped to disposable test virtual devices. They change the test device's state. Do not clear an existing user's data. The supplied build script does not create a device or start ADB.

```powershell
$adb = '..\.work\sdk\platform-tools\adb.exe'
& $adb -P 5041 -s emulator-5580 emu avd name
& $adb -P 5041 -s emulator-5580 shell cmd connectivity airplane-mode enable
& $adb -P 5041 -s emulator-5580 shell dumpsys battery unplug
& $adb -P 5041 -s emulator-5580 shell input keyevent KEYCODE_WAKEUP
& $adb -P 5041 -s emulator-5580 install -r -t app/build/outputs/apk/debug/app-debug.apk
& $adb -P 5041 -s emulator-5580 install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
& $adb -P 5041 -s emulator-5580 shell pm clear dev.daymark.watch
& $adb -P 5041 -s emulator-5580 shell am instrument -w -r dev.daymark.watch.test/androidx.test.runner.AndroidJUnitRunner
& $adb -P 5041 -s emulator-5580 shell dumpsys connectivity
& $adb -P 5041 -s emulator-5580 shell dumpsys meminfo dev.daymark.watch
```

On the isolated emulator, a fresh install of the delivery file used the following commands. The uninstall step removes Daymark data and any previously forced ABI. It is only for this disposable emulator.

```powershell
& $adb -P 5041 -s emulator-5580 uninstall dev.daymark.watch
& $adb -P 5041 -s emulator-5580 install -r ..\Daymark.apk
& $adb -P 5041 -s emulator-5580 shell dumpsys package dev.daymark.watch
& $adb -P 5041 -s emulator-5580 shell am start -W -n dev.daymark.watch/.MainActivity
```

Additional checks used `shell settings put system font_scale 1.3`, `shell cmd locale set-app-locales dev.daymark.watch --user 0 --locales ar-EG` on API 34, rotary input, swipe back and the system keyboard. On API 36 the keyboard's own keys committed the complete question correctly. Injecting a text string directly with ADB did not reproduce normal keyboard composition on this image.

## Exploratory checks

* The 135M starter and the optional 360M model each answered a typed question about the capital of France in airplane mode. During development the API 34 emulator showed about 180 MiB and 348 MiB process PSS after the respective answers, then about 70 MiB after backgrounding. Peak memory may be higher.
* In the API 30 cache test, the same 36-token prompt reused 35 tokens on repetition. The two seven-token responses took 1,869 ms and 390 ms. The follow-up retained 43 of 60 prompt tokens. These timings include the engine call and exclude model-file staging.
* On API 34 the equivalent repeat took 1,149 ms and 252 ms, again reusing 35 tokens. A separate fresh installation of the delivered APK selected x86-64 and answered “The capital of France is Paris.” with no active network. Switching to Arabic and using the rotary menu returned ٨٫٠٤٦٧٢ كم for five miles.
* On API 36 the delivered APK also selected x86-64. The system keyboard sent a question in airplane mode. The [answer](screens/reply-en.png) was Paris. For the follow-up “Which country is that in” the model named France and added an imprecise description of its location. These checks establish end-to-end generation. Verify important facts separately. The process showed 165,838 KiB PSS after the first answer and 44,182 KiB after the follow-up and leaving the foreground.
* Cancellation tests cover queued and active work, cross-thread cancellation during streaming and a clean retry. The exact instant of interruption inside native weight loading or prompt evaluation was not controlled.
* An actual optional download was interrupted, cancelled and retried. A same-size damaged copy on the disposable device was rejected. Repair recovered the pinned SHA-256 and removing 360M left 135M usable. SHA-256 and exact lengths for both models are in [the design](DESIGN.md).
* The test harness simulated speech results, cancellation, missing services and Clock handoff. No real alarm was created. On a test image with no usable offline voice the app offered text. Live dictation, speech quality and vendor clock behavior are device-dependent.
* No physical watch was connected. Battery drain, heat, hardware latency and Arabic generative quality have no measured guarantee. Android's [ABI overview](https://developer.android.com/ndk/guides/abis) and [page-size guidance](https://developer.android.com/guide/practices/page-sizes) describe the packaging checks.

## ARM checks

This check runs ARM instructions through QEMU user mode on an x86-64 test system. It is independent of Android's native translation layer. It links the same release object `daymark.cpp.o` and the four llama.cpp and ggml static libraries into standalone programs for the two ARM ABIs. The small [fixture](../tools/arm_smoke.cpp) implements just the JNI callbacks for a test question. Real code loads the GGUF, evaluates the prompt twice, streams token bytes and destroys the native context. The test checks a CPU-family mismatch, a bounded reply containing Paris, identical answers and exact prefix reuse. This does not exercise Android UI, the ART runtime or dynamic loading on ARM.

After a standard build, run the following in Daymark on Windows.

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\tools\build-arm-checks.ps1
```

The outputs are `app/build/arm-checks/smoke-arm64-v8a` and `app/build/arm-checks/smoke-armeabi-v7a`. Use a disposable Linux-compatible test environment with [QEMU user-mode](https://www.qemu.org/docs/master/user/main.html). The test here used the two [Debian qemu-user-static](https://packages.debian.org/bookworm/amd64/qemu-user-static/download) executables extracted from a checksum-verified package inside the workspace. No QEMU dependency ships in the app. Run each command in a directory containing the matching executable, test program and verified GGUF. The guest base argument reserves a virtual address range for 32-bit instructions.

```sh
model=SmolLM2-135M-Instruct-Q4_K_M.gguf
timeout 250 ./qemu-aarch64-static -cpu cortex-a53 ./smoke-arm64-v8a "$model"
timeout 250 ./qemu-arm-static -B 0x200000000 -cpu cortex-a15 ./smoke-armeabi-v7a "$model"
model=SmolLM2-360M-Instruct-Q4_K_M.gguf
timeout 250 ./qemu-arm-static -B 0x200000000 -cpu cortex-a15 ./smoke-armeabi-v7a "$model"
timeout 250 ./qemu-aarch64-static -cpu cortex-a53 ./smoke-arm64-v8a "$model"
```

Forcing an ARM64 library on an x86-64 Wear emulator initially produced SIGILL during a quantized dot product under the Android translation layer. The package now checks the CPU family at session creation and reports an unavailable engine on a mismatch. [Android ABI selection](https://developer.android.com/ndk/guides/abis) normally picks the matching library. Repeating the forced-ABI test kept the app process alive on all three emulators. An immediate local calculation returned 126 for 18 × 7 on API 30 and 34, and the time command worked on API 36. A separate ARM64 system image could not boot reliably on this x86 Windows host. No full ARM system test is claimed.

All four ARM checks passed. Each run loaded the specified model, returned “The capital of France is Paris.” twice, reused 35 of the 36 prompt tokens on repetition and shut down cleanly. The times below are for software emulation only. They cannot predict relative speed on a watch.

| Guest CPU | GGUF | First question | Repeat |
| --- | --- | ---: | ---: |
| ARMv7 · Cortex-A15 | 135M | 11,324 ms | 2,621 ms |
| ARMv7 · Cortex-A15 | 360M | 28,388 ms | 6,128 ms |
| ARM64 · Cortex-A53 | 135M | 39,640 ms | 9,893 ms |
| ARM64 · Cortex-A53 | 360M | 105,624 ms | 24,878 ms |
