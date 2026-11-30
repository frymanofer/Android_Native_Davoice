# Wake word on audio your app already captures (no microphone access)

If your app already records the microphone, you can pass the audio you have to the wake word. These calls
**never open the microphone**. Your app keeps full control of the audio.

**Audio format:** 16 kHz, mono, 16-bit PCM, as `ShortArray`. Any block size works: 512, 1280, 4096
samples, or a different size on every call.

| Mode | Use it when | Calls | Result |
|---|---|---|---|
| **Streaming** | You want continuous wake word detection on your audio stream | `startKeywordDetectionExternal(useVadGate)`, then `pushAudio(pcm, length)` for every block, then `stopKeywordDetectionExternal()` | `onDetection` |
| **One-shot** | You already have a ~2 s clip that may contain the wake word | `detectOnce(pcm, length)` | Returned by the call |

The examples use `WakewordController` from this repo. The Java version of the same API is
`WakeWordDetectionAPI` in [Android_Native_Wake_Word](https://github.com/frymanofer/Android_Native_Wake_Word)
(see its `EXTERNAL_AUDIO_API.md`).

## 1. Add the library to your app

1. Copy these from this repo into your project:
   - `libs/com/davoice/keyworddetection/` (a local Maven repository) to `libs/com/davoice/keyworddetection/`
     in your project root;
   - `app/src/main/java/io/davoice/example/voice/WakewordController.kt`, and the `WakeWordModel` data
     class from `app/src/main/java/io/davoice/example/DemoConfig.kt`. Change the package names to yours.
2. In `settings.gradle.kts`, under `dependencyResolutionManagement { repositories { … } }`:
   ```kotlin
   maven { url = uri("$rootDir/libs") }
   ```
3. In `app/build.gradle.kts` (use the `keyworddetection` version from this repo's `app/build.gradle.kts`):
   ```kotlin
   dependencies {
       implementation("com.davoice:keyworddetection:<version>")
       implementation("androidx.core:core-ktx:1.12.0")
       implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
   }
   ```
4. Put these files in `app/src/main/assets/`:
   - your wake word model from DaVoice, for example `hey_assistant.dm`;
   - `layer1.dm` from `app/src/main/assets/` in this repo. It holds the shared audio front-end and the
     voice-activity (VAD) model. Keep the file name `layer1.dm`. Every DaVoice wake word model uses this same
     file, so you don't need a version that matches your model.
5. If your release build uses R8 / ProGuard, add to `proguard-rules.pro`:
   ```
   -keep class com.davoice.** { *; }
   -keep class ai.onnxruntime.** { *; }
   ```

The wake word library needs Android 6.0 (API 23) or newer on arm64-v8a devices.

## 2. Create the detector and set the license

```kotlin
val wakeword = WakewordController(context)
wakeword.create(listOf(WakeWordModel(
    "hey_assistant.dm",   // your model (asset name or absolute path)
    0.9f,                 // threshold: use the value DaVoice gave you with the model
    2,                    // consecutive 80 ms frames that must pass the threshold
    1000L)))              // minimum time between two detections of the same model
check(wakeword.setKeywordDetectionLicense(DAVOICE_LICENSE_KEY))
wakeword.onDetection = { modelName, _ -> onWakeWord(modelName) }   // called on the pushAudio() thread
wakeword.warmUpExternalAudio()   // optional, once (~0.3 s); otherwise the first call does it
```

`create`, `warmUpExternalAudio`, `detectOnce`, `startKeywordDetectionExternal` and
`stopKeywordDetectionExternal` are `suspend` functions; call them from a coroutine.

## 3a. Streaming

```kotlin
wakeword.startKeywordDetectionExternal(useVadGate = true)   // false if it could not start

// Your capture loop, on a background thread:
val block = ShortArray(4096)
while (capturing) {
    val n = audioRecord.read(block, 0, block.size)   // or however you receive your audio
    if (n > 0) wakeword.pushAudio(block, n)           // detections -> onDetection
}

wakeword.stopKeywordDetectionExternal()
```

- **Block size.** Any size works. The detector works on 80 ms frames (1280 samples) and keeps the remainder
  for the next call. A 4096-sample block is 3.2 frames.
- **The buffer is copied.** You can reuse or overwrite your buffer as soon as `pushAudio()` returns.
- **Blocking call.** `pushAudio()` runs the models on the calling thread: about 3–5 ms of CPU per 80 ms of
  audio, so 10–20 ms for a 4096-sample block, and up to about 60 ms when the VAD gate opens. Call it from
  your capture thread or a worker thread, never the UI thread. If your capture callback must return at once,
  hand the blocks to a worker thread with a queue.
- **Audio as bytes.** If your audio arrives as little-endian `ByteArray`, convert it first:
  ```kotlin
  val pcm = ShortArray(bytes.size / 2)
  ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
  ```
- **Pushing faster than real time.** It is fine to push buffered audio faster than real time. The minimum time
  between two detections is measured in audio, not on the wall clock.

**VAD gate (`useVadGate = true`).** A small voice-activity model checks every 80 ms frame, and the wake word
models run only while someone is speaking. This saves most of the CPU in silence.
- While no one speaks, the last second of audio is kept. When speech starts, that second is processed first,
  so the start of the wake word is not lost.
- Settings: `wakeword.setExternalVadGate(speechThreshold, hangoverMs, preRollMs)`. Defaults are 0.4 /
  2500 ms / 1000 ms. If your input level is low (very quiet speech may not open the gate), lower
  `speechThreshold`, for example to 0.3.
- `wakeword.isExternalVadGateActive()` returns true while the gate is working. It needs `layer1.dm`; without
  it, every frame is scored.

## 3b. One-shot: check one clip

```kotlin
// pcm: ShortArray of ~2 s, 16 kHz mono
val r = wakeword.detectOnce(pcm)
if (r.error == null && r.detected) {
    // r.modelName, r.maxScore (0..1), r.detectedAtMs, r.processingMs
}
```

- **`onDetection` not called.** Read the result instead.
- **Independent calls.** Each call starts from the same clean state.
- **Same rule as streaming.** Every position in the clip is checked: score ≥ threshold for the required number
  of consecutive frames.
- **Silence after the clip.** 1 s of silence is appended, so a wake word that ends right at the end of the
  clip still counts. Change it with `wakeword.setExternalOneShotTailPadMs(ms)` (0–3000).
- **Speed.** About 110–180 ms per 2 s clip on a Galaxy S20 FE.

| `OneShotResult` field | Meaning |
|---|---|
| `detected` | `true` when a model passed its threshold for the required number of consecutive frames |
| `modelName` | The model that fired; if none fired, the model with the highest score |
| `maxScore` | That model's highest score in the clip |
| `detectedAtMs` | Position in the clip (ms) where the detection fired; `-1` if none |
| `processingMs` | Time the call took |
| `error` | `null` when the clip was processed; otherwise the reason it wasn't (not licensed, streaming running, …) |

## 4. Clean up

```kotlin
wakeword.destroyInstance()   // stops detection and releases the models
```

## Rules

- The own-audio calls and microphone detection (`startKeywordDetection`) can't run at the same time.
  `startKeywordDetectionExternal()` returns false while microphone detection runs.
- Don't call `detectOnce()` or `startKeywordDetectionExternal()` from inside `onDetection`.
- `replaceKeywordDetectionModel()` stops own-audio streaming. Call `startKeywordDetectionExternal()` again
  after it.
- Not available with own audio: the speaker-verification gate, echo-cancellation routing and pause/unpause.
  They belong to microphone detection.

## All own-audio calls (`WakewordController`)

| Call | What it does |
|---|---|
| `warmUpExternalAudio()` | Optional one-time warm-up |
| `startKeywordDetectionExternal(useVadGate = true)` | Starts streaming detection; `false` if it could not start |
| `pushAudio(pcm, length = pcm.size)` | Passes one block of audio |
| `stopKeywordDetectionExternal()` | Stops streaming; later `pushAudio()` calls are ignored |
| `isKeywordDetectionExternalRunning()` | `true` while streaming |
| `setExternalVadGate(speechThreshold, hangoverMs, preRollMs)` | VAD gate settings |
| `isExternalVadGateActive()` | `true` while the VAD gate is working |
| `detectOnce(pcm, length = pcm.size)` | One-shot check of a clip → `OneShotResult` |
| `setExternalOneShotTailPadMs(ms)` | Silence appended after a one-shot clip |
