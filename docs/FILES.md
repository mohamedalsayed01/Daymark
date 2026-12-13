# Daymark files

Paths are relative to the watch workspace. All project files below are new. The three original projects have no edits or deletions.

## Delivery

* `Daymark.apk` — signed, non-debuggable app for personal installation.
* `Daymark-source.zip` — the exact project files listed below, including this index.
* `MORNING_REPORT.md` — results, decisions and caveats.
* `SHA256SUMS.txt` — SHA-256 for the APK and the source ZIP.

## Project

The source archive contains 65 files.

```text
Daymark/.gitignore
Daymark/README.ar.md
Daymark/README.md
Daymark/app/build.gradle
Daymark/app/src/androidTest/java/dev/daymark/watch/NativeEngineTest.java
Daymark/app/src/androidTest/java/dev/daymark/watch/WatchTest.java
Daymark/app/src/main/AndroidManifest.xml
Daymark/app/src/main/assets/licenses/NOTICE.txt
Daymark/app/src/main/assets/licenses/apache.txt
Daymark/app/src/main/assets/licenses/llama.txt
Daymark/app/src/main/cpp/CMakeLists.txt
Daymark/app/src/main/cpp/daymark.cpp
Daymark/app/src/main/java/dev/daymark/watch/Arabic.java
Daymark/app/src/main/java/dev/daymark/watch/ChatSession.java
Daymark/app/src/main/java/dev/daymark/watch/Engine.java
Daymark/app/src/main/java/dev/daymark/watch/Issue.java
Daymark/app/src/main/java/dev/daymark/watch/MainActivity.java
Daymark/app/src/main/java/dev/daymark/watch/Model.java
Daymark/app/src/main/java/dev/daymark/watch/ModelDownload.java
Daymark/app/src/main/java/dev/daymark/watch/ModelStore.java
Daymark/app/src/main/java/dev/daymark/watch/NativeEngine.java
Daymark/app/src/main/java/dev/daymark/watch/QuestionEditor.java
Daymark/app/src/main/java/dev/daymark/watch/QuickTools.java
Daymark/app/src/main/java/dev/daymark/watch/SpeechOutput.java
Daymark/app/src/main/java/dev/daymark/watch/StopSignal.java
Daymark/app/src/main/java/dev/daymark/watch/Utf8Stream.java
Daymark/app/src/main/java/dev/daymark/watch/WatchModel.java
Daymark/app/src/main/java/dev/daymark/watch/WatchViews.java
Daymark/app/src/main/res/drawable/ic_daymark.xml
Daymark/app/src/main/res/drawable/ic_keyboard.xml
Daymark/app/src/main/res/drawable/ic_mic.xml
Daymark/app/src/main/res/drawable/ic_tools.xml
Daymark/app/src/main/res/values-ar/strings.xml
Daymark/app/src/main/res/values/strings.xml
Daymark/app/src/main/res/values/styles.xml
Daymark/app/src/main/res/xml/locales.xml
Daymark/app/src/main/res/xml/no_export.xml
Daymark/app/src/test/java/dev/daymark/watch/ChatSessionTest.java
Daymark/app/src/test/java/dev/daymark/watch/ModelStoreTest.java
Daymark/app/src/test/java/dev/daymark/watch/QuickToolsTest.java
Daymark/app/src/test/java/dev/daymark/watch/Utf8StreamTest.java
Daymark/build.gradle
Daymark/build.ps1
Daymark/docs/DESIGN.md
Daymark/docs/FILES.md
Daymark/docs/REFERENCE_REVIEW.md
Daymark/docs/VERIFICATION.md
Daymark/docs/screens/conversion-ar.png
Daymark/docs/screens/home-ar.png
Daymark/docs/screens/home-en.png
Daymark/docs/screens/models-en.png
Daymark/docs/screens/reply-en.png
Daymark/docs/screens/timer-ar.png
Daymark/gradle.properties
Daymark/gradle/wrapper/gradle-wrapper.jar
Daymark/gradle/wrapper/gradle-wrapper.properties
Daymark/gradlew
Daymark/gradlew.bat
Daymark/settings.gradle
Daymark/tools/arm_smoke.cpp
Daymark/tools/build-arm-checks.ps1
Daymark/tools/check_apk.py
Daymark/tools/prepare.py
Daymark/tools/test_check_apk.py
Daymark/tools/test_prepare.py
```

## Local build and review files

These directories stay out of the archive. Keep the signing key local. It is required for installing future updates over this build.

| Path | Role |
| --- | --- |
| `.work/sdk/` | Android SDK, NDK, CMake and ADB |
| `.work/gradle/` | Gradle distribution and dependency caches |
| `.work/downloads/` | Two pinned inputs for a fresh offline build |
| `.work/android/debug.keystore` | Local development key |
| `.work/PLAN.md`, `.work/concepts_brief.md`, `.work/implementation_readiness_report.md` | Planning and independent review |
| `.work/2026-12-13_DRIFT_REPORT.md` | Final comparison of the implementation with the design |
| `.work/harness2-library/` | Local notes on environment fixes |
| `.work/originals.json` | Reference paths, times, sizes and hashes before work |
| `.work/logs/` | Build, test and verification evidence |
| `.work/GENERATED_FILES.txt` | Detailed workspace inventory at handoff, excluding reference projects |
| `Daymark/.deps/` | Engine sources and starter weights, prepared from pinned inputs |
| `Daymark/.gradle/`, `Daymark/build/`, `Daymark/app/.cxx/`, `Daymark/app/build/` | Generated Android and native build state, reports and APK outputs |
| `Daymark/graphify-out/` | Local code graph |

Temporary emulator images, duplicate build trees, download archives and test drafts were working copies. No files in the three reference trees were used as build inputs.
