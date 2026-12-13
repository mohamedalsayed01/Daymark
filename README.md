# Daymark

**Standalone Offline AI Assistant for Wear OS · مساعد ذكي مستقل يعمل أوفلاين على ساعات Wear OS**

[English Overview](#what-is-daymark) · [الشرح بالعربي](#ما-هو-مشروع-daymark) &lrm;· [الدليل العربي الكامل](README.ar.md) &lrm;· [Design](docs/DESIGN.md) · [Source review](docs/REFERENCE_REVIEW.md) · [Verification](docs/VERIFICATION.md) · [Files](docs/FILES.md)

---

## What is Daymark?

**Daymark** is a standalone, privacy-first **Wear OS** AI assistant (Android API 30+ / Wear OS 3–6, round displays, ARM64 & ARMv7) designed to answer questions directly on your smartwatch — **even in airplane mode, with no phone companion, no cloud server, and no account required**.

### Key Features
- **On-Watch Local LLM (`llama.cpp` via JNI):** Runs a quantized language model directly on the watch CPU using `mmap` and KV-cache prefix reuse for faster follow-ups.
- **Bundled + Optional Models:** Ships with **SmolLM2 135M Instruct (`Q4_K_M`)** inside the APK for immediate offline use, plus an optional in-app HTTPS download for **SmolLM2 360M Instruct (`Q4_K_M`)** from Hugging Face with strict SHA-256 verification. *(Note: both small models work best in English and may make mistakes, especially in Arabic.)*
- **Instant Local Tools (English & Arabic):** Common requests — **time, date, battery level, arithmetic, unit conversions** (`km`/`mi`, `m`/`ft`, `kg`/`lb`, `°C`/`°F`), and **confirmed Clock timers** — run through deterministic local code immediately without invoking the LLM, supporting both English and Arabic (including Egyptian Arabic phrases).
- **Watch-Native UX:** Designed for small round screens with voice dictation (editable before sending), keyboard input, rotary crown/bezel scrolling, live streaming answers with a pinned **Stop** button, and opt-in offline **Read aloud** (TTS).
- **Private & Memory-Conscious:** Keeps up to 4 completed turns in RAM only (no saved transcripts, no cloud backup), and automatically stops foreground work and releases native model memory when leaving the app.

<p>
  <img src="docs/screens/home-en.png" width="190" alt="Home screen with speak, keyboard and tools controls">
  <img src="docs/screens/reply-en.png" width="190" alt="On-watch answer with token count and elapsed time">
  <img src="docs/screens/models-en.png" width="190" alt="Models and their storage requirements">
</p>

---

<div dir="rtl">

## ما هو مشروع Daymark؟

تطبيق **Daymark** هو **مساعد ذكي مستقل يعمل أوفلاين بالكامل** على ساعات **Wear OS** (أندرويد 11 / API 30 فأحدث، للشاشات الدائرية ومعالجات ARM64 و ARMv7) — يتيح لك طرح الأسئلة والحصول على إجابات مباشرة على الساعة **حتى في وضع الطيران، وبدون الحاجة لموبايل مرافق أو إنترنت أو حساب سحابي**.

### أبرز المميزات
- **نموذج ذكاء اصطناعي محلي على الساعة (`llama.cpp` عبر JNI):** يشغّل نموذجاً لغوياً صغيراً مباشرة على معالج الساعة مع إعادة استخدام الذاكرة المؤقتة (KV-cache) لتسريع الأسئلة المتتابعة.
- **نموذج مدمج + نموذج اختياري:** يأتي نموذج **SmolLM2 135M (`Q4_K_M`)** مدمجاً داخل ملف التطبيق للعمل فوراً بدون إنترنت، مع إمكانية تنزيل نموذج **SmolLM2 360M (`Q4_K_M`)** اختيارياً من Hugging Face مع تحقق كامل بالبصمة (`SHA-256`). *(ملحوظة: النماذج الصغيرة تعمل بشكل أفضل في اللغة الإنجليزية، وقد تخطئ أو تكرر الكلام خاصة في العربية).*
- **أدوات محلية فورية بالعربي والإنجليزي:** يفهم أوامر سريعة باللغتين (بما فيها **العامية المصرية**) مثل **الوقت والتاريخ ونسبة البطارية والعمليات الحسابية وتحويل الوحدات** (كم/ميل، متر/قدم، كجم/رطل، مئوي/فهرنهايت) **وضبط المؤقّت** عبر تطبيق الساعة — وتُنفَّذ فوراً بدون انتظار نموذج الذكاء الاصطناعي.
- **تجربة استخدام مصممة للساعة الدائرية:** يدعم الإملاء الصوتي مع إمكانية مراجعة وتعديل النص قبل الإرسال، ولوحة المفاتيح، والتمرير عبر التاج أو الإطار الدوار (Rotating Bezel)، وعرض الإجابة كلمة بكلمة مع زر **إيقاف** ثابت، وخاصية **القراءة الصوتية الأوفلاين**.
- **خصوصية وإدارة ذكية للذاكرة:** يحتفظ بآخر 4 محادثات في الذاكرة المؤقتة فقط بدون حفظ سجل على التخزين أو رفع بيانات للسحابة، ويفرّغ ذاكرة النموذج تلقائياً عند الخروج من التطبيق.

لشرح الاستخدام والتثبيت بالتفصيل بالعربية، راجع [الدليل العربي الكامل (README.ar.md)](README.ar.md).

<p dir="rtl">
  <img src="docs/screens/home-ar.png" width="190" alt="الصفحة الرئيسية وفيها الميكروفون والكيبورد والأدوات">
  <img src="docs/screens/conversion-ar.png" width="190" alt="تحويل خمسة أميال إلى كيلومترات">
  <img src="docs/screens/timer-ar.png" width="190" alt="طلب مؤقت خمس دقائق قبل فتح تطبيق الساعة">
</p>

</div>

---

## Install on a watch

If you are building from a fresh GitHub clone, generate `app/build/outputs/apk/sideload/app-sideload.apk` using [Build from source on Windows](#build-from-source-on-windows) below. If you received a prepared `Daymark.apk` next to this folder, it is a non-debuggable sideload build signed with a local Android development certificate. This is for personal testing. A public release needs your own long-term signing key. Keep the development keystore in the private build directory if you want to install compatible updates later.

* Use a Wear OS watch with Android API 30 or later and ARM64 or ARMv7 userspace. The standard APK also includes x86-64 for testing. A physical watch has not been tested.
* Budget about 120 MB for the APK, 105 MB for first-use weights, plus installation space, compiled code and free working storage. The optional model uses another 271 MB. Repair may temporarily require a second copy.
* Pair the computer with the watch using its wireless debugging screen. Pairing and connection ports may differ. Follow [Android's Wear OS setup](https://developer.android.com/training/wearables/get-started/debugging) and [ADB instructions](https://developer.android.com/tools/adb). Use a trusted network. Turn off wireless debugging when finished.

From the Daymark project folder in PowerShell, with the supplied SDK and APK in place, replace the example values with the addresses shown on your watch. Enter any pairing code at the prompt.

```powershell
$adb = '..\.work\sdk\platform-tools\adb.exe'
& $adb pair '<watch-ip>:<pairing-port>'
& $adb connect '<watch-ip>:<connection-port>'
& $adb devices -l
& $adb -s '<watch-serial-from-devices>' install -r '..\Daymark.apk'
```

Check that the serial belongs to the watch before installing. If Android rejects an update due to a different certificate, rebuild with the original signing key. Removing the installed app would also delete its model files and preference.

Let Android choose the CPU architecture. The native engine checks that the loaded library matches the preferred CPU family. Forcing an ARM library on an x86 emulator caused a native translation failure in testing. An in-place update can inherit that override. Use a clean test emulator or explicitly select its native ABI when correcting a test install. A 32-bit x86 emulator needs the special build below.

## First conversation

1. Tap the keyboard icon. Try `What is the capital of France?` and tap **Send**. The first model question extracts and verifies the built-in file. A progress bar and **Stop** stay available during preparation.
2. Read the answer or scroll using touch, the crown or the bezel. **Reply** returns to input and keeps context. **History** shows the last four completed turns. Swipe right to go back. You can reopen the current conversation from the four-shape tools button.
3. **Stop** keeps partial text separate from completed turns. **Try again** resubmits the question. **Edit question** lets you shorten it. **New chat** asks for confirmation before clearing the session.
4. Under **Tools → Models**, choose the optional 360M file only if you want it. The 271 MB transfer is a foreground HTTPS download from Hugging Face. Use Wi-Fi, keep the app open, and allow for metered data if the watch selects another connection. A successful switch starts a new conversation. **Remove 360M** returns to the built-in model if necessary.

The app uses the system language for English or Arabic controls. Local tools understand both languages regardless of UI language. Try any of the following complete requests.

| Task | English | العربية |
| --- | --- | --- |
| Time, date, battery | `What time is it?`, `Date`, `Battery` | `الساعة كام؟`، `التاريخ`، `نسبة البطارية` |
| One arithmetic operation | `18 × 7`, `1/3` | `١٢ ضرب ٨`، `١٠ على ٢` |
| Convert quantities | `5 miles to km`, `32 F to C` | `٥ أميال إلى كم`، `٣٢ فهرنهايت إلى مئوي` |
| Timer | `Set a timer for 5 minutes` | `ظبط تايمر دقيقتين` |

Conversions cover miles and kilometres, feet and metres, pounds and kilograms, and Celsius and Fahrenheit. Arithmetic accepts signed decimals, up to 12 whole digits and 8 fractional digits, and rounds to 6 places. Timers take one whole unit of seconds, minutes or hours, from one second through 24 hours. Tap **Open Clock** to hand off the duration. Check the clock's screen to confirm the timer. Model answers cannot execute commands.

## Boundaries and privacy

* The file included in the APK is [SmolLM2 135M Instruct](https://huggingface.co/HuggingFaceTB/SmolLM2-135M-Instruct). The larger choice is [SmolLM2 360M Instruct](https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct). Both are small Q4_K_M quantizations. They work best in English, can repeat themselves and can be wrong. Arabic controls and tools do not guarantee fluent Arabic generation.
* A question can contain 240 UTF-16 code units after trimming. Some characters use two units. Daymark reserves 64 tokens for the answer within 512 total tokens. Oldest question-and-answer pairs drop out together if space is needed. A single large input may still need shortening. Only completed model turns enter the next prompt.
* No account, phone companion, local server or cloud chat is involved. The app opens a network connection only to install or repair the optional file after confirmation. System keyboards and dictation have separate settings and may send data off the watch. Dictation requests offline mode. **Read aloud** selects an installed voice reported as offline for English or Arabic.
* Daymark stores the model choice and verified model files in app-private storage. It does not persist a chat transcript or write prompts to application logs. Android can retain the stopped activity in memory. Starting over, changing models, finishing the activity or losing the process clears the conversation. Leaving the foreground stops active generation and downloads and queues native memory release.

## Build from source on Windows

Use PowerShell 5.1 or 7, JDK 21, Python 3.11+ and an Android SDK with platform 36, build tools 35.0.0, NDK 28.2.13676358 and CMake 3.22.1. Platform tools are needed for device testing. The launcher uses the adjacent `../.work/sdk` when available. On another machine pass `-SdkPath` or set `ANDROID_HOME`. Pick a shallow checkout path to leave room for NDK filenames.

```powershell
# This prepared workspace has the required Gradle and model caches.
.\build.ps1 -Offline

# Fresh source checkout with a local SDK and first-run network access.
.\build.ps1 -SdkPath $env:ANDROID_HOME
```

The script scopes tool settings to the process, caps Gradle and native compilation at two workers, and restores the environment. It runs Python and JVM tests, lint on all three variants, native compilation, APK packaging, signature, ZIP alignment, manifest, starter hash and native ABI checks. No emulator is started by the build. See [Android's page-size checks](https://developer.android.com/guide/practices/page-sizes).

| Output under `app/build/outputs/apk/` | Purpose |
| --- | --- |
| `sideload/app-sideload.apk` | Installable, non-debuggable local build |
| `debug/app-debug.apk` | Debuggable build for Android tests |
| `androidTest/debug/app-debug-androidTest.apk` | Instrumentation test package |
| `release/app-release-unsigned.apk` | Unsigned output for a separate release signing process |

The checked-in [Gradle wrapper](https://gradle.org/release-checksums/) uses Gradle 8.14.9. Android plugin 8.13.2 compiles Java 17 sources. `tools/prepare.py` verifies both downloads before installation into ignored `.deps/`. The launcher caches verified originals in the work directory's `downloads/`. Keep `llama.zip`, `SmolLM2-135M-Instruct-Q4_K_M.gguf` and Gradle's cache for offline recovery. The source ZIP omits build caches, keys, binaries produced by the build, and weights. Component revisions and licenses are in [NOTICE.txt](app/src/main/assets/licenses/NOTICE.txt) and the [design](docs/DESIGN.md).

## Tests and recovery

Use a disposable Wear OS emulator. Install both debug APKs on the same emulator. Replace the serial with its actual value. The 32-bit x86 Wear OS 3 image needs `.\build.ps1 -Offline -Wear3Emulator` first. The normal build has no x86-only dependency.

```powershell
$adb = '..\.work\sdk\platform-tools\adb.exe'
$serial = '<test-emulator-serial>'
& $adb -s $serial install -r -t app/build/outputs/apk/debug/app-debug.apk
& $adb -s $serial install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
& $adb -s $serial shell am instrument -w -r dev.daymark.watch.test/androidx.test.runner.AndroidJUnitRunner
```

| Symptom | Recovery |
| --- | --- |
| Microphone or speech service is unavailable | Use the keyboard. For reading, install a compatible offline system voice if available. |
| The optional model is missing or damaged | Select 135M for offline use, or choose **Repair 360M** with space for a new copy. Failed transfers keep the previous file. |
| A stopped transfer is still unwinding | Network reads have a 15-second timeout. The next worker operation waits for safe cleanup. |
| Engine unavailable | Check that Android chose its preferred CPU family. Local tools still work. Use a supported device and a matching build. |
| Answer stops early | The UI marks the token limit. Try one short question, clear unrelated history, or use the smaller model if the watch is struggling. |
| Gradle cannot find the SDK or starter | Use `build.ps1`. Check the named SDK packages, Java and Python. If a checksum fails, replace the named corrupt cached download from its pinned source. Never bypass verification. |
