# Reference review

These observations come from reading the three local revisions. They describe paths in the source and risks that follow from them. None of the applications was executed or edited. Daymark uses original application code and obtains its engine from upstream.

## wear-llm · 896db553d0ac3182047c5534aa74294bd4b09896

* `App.tsx` dispatches local commands before streaming chat. Its generation counter invalidates old work on Clear. `tools.ts:190` shows how to save inference time on a watch. Daymark uses a tightly matched subset, a per-request identity, and explicit feedback for actions.
* `android/app/src/main/java/com/wearllmapp/SpeechModule.kt` delegates dictation to the system. `TtsModule.kt` queues speech and stops it on shutdown. Daymark keeps text input available and makes audio playback a user decision.
* In `App.tsx:270–292`, the stream reader advances its offset through an entire chunk and discards JSON parse failures. An event split over two callbacks can disappear. The completion handler at line 305 also lacks an HTTP status check. Daymark streams token bytes through JNI with an incremental UTF-8 decoder.
* `LlamaServerModule.kt:31–89` accepts any successful local health response and treats size above a threshold as evidence of a model. The sidecar has a separate lifetime. Daymark opens an integrity-checked private file and has no listening socket.
* `tools.ts:1904–1927` infers errors from English prefixes. The manifest requests access to contacts, calendars, location, sensors, media and settings for its wider scope. Daymark returns typed command results and limits external actions to an explicit clock handoff. The reference's one first-party Jest test mounts the app. A parser, interrupted turn and model corruption all merit independent tests.

## wear-os-local-llm · 13d06413d77e19b3fceb561c472d85dd7f009f57

* `app/src/main/java/net/buildbox/app/lfmchat/llm/LlmEngine.kt` isolates load, stream and release. `LlamaCppEngine.kt` puts JNI calls on one worker. `presentation/MainActivity.kt:53–62` stages weights in internal storage for file-backed mapping. Daymark combines these choices with a bounded context and elapsed-time metrics.
* `app/src/main/cpp/CMakeLists.txt` forces OpenCL on and points at a separately supplied vendor library even for the documented CPU quick start. The README reports sustained GPU stalls on the author's watch. Daymark builds a static CPU backend for ARMv7 and ARM64 without requiring a vendor OpenCL library.
* The demo's internal file check compares lengths, so a same-size replacement can be missed. `MainActivity` only exposes a fixed demo question and never calls engine release. A failure between loading weights and setting the loaded flag in `LlamaCppEngine` can also bypass cleanup. Daymark uses content hashes and owns model/context allocation with RAII, including failures.
* `llama-android.cpp:513–527,625–646` logs input and returns the same null result for decode failure and normal completion. Its process-wide signal handler and per-token file writes are costly diagnostics for regular use. Daymark distinguishes error, cancellation, limits and completion, and keeps elapsed measurements in memory.

## WearLlama · 7c393f1258a33893f193dfe87edf18613e37ba4b

* In `app/src/main/java/com/gemmeh/wearllama/presentation`, the picker, repository and load state split model choice from chat. Progress feedback, a staged file, streaming turns and reset are natural watch interactions. Daymark keeps those ideas and bundles a first model so that Q&A works immediately offline.
* `ModelRepository.kt:57–122` trusts any nonempty cached file, uses moving download URLs, and deletes the old target before rename. A partial or stale artifact may be accepted. The new installer pins bytes and SHA-256, caps the stream and publishes only by atomic replacement after validation.
* `MainActivity.kt:163–177,254–290` launches voice recognition and offers Speak and Reset. A manual keyboard action is missing despite the README. Activity-owned messages can vanish during recreation. Daymark uses lifecycle-retained session state, keyboard access from the home screen, and recovery when system speech is missing.
* `com/arm/aichat/internal/InferenceEngineImpl.kt:220–255,284–326` can return after a prompt error without restoring the ready state. Cleanup and destruction use blocking dispatch, including destruction called by the activity. Daymark cancels cooperatively, schedules teardown on the worker and guards callbacks against stale updates. This reference has no top-level app license file. Daymark depends directly on the separate upstream llama.cpp project.
