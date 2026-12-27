# Android system Text-to-Speech — active voice output

Status: Tiny-Swara and Mithi Tiny have been retired from the active DEADSHOT Android application at the owner's direction.

## Active implementation

- Conversational replies use Android's native `TextToSpeech` API through `AudioSpeechOutput`.
- Long-form narration uses `AndroidPlatformNarrationEngine` to synthesize app-private WAV chunks.
- Voice selection is restricted to installed offline Android voices. A network-required voice is never silently selected.
- The selected engine, voice and locale are locked per channel after successful synthesis. If that voice is unavailable later, the task fails visibly instead of silently changing narrator identity.
- Speech rate and pitch are adjusted through Android's native TTS controls. These controls are bounded and do not load an additional neural model.
- Speech recognition remains separate: offline Whisper Tiny is an ASR input model, not a TTS engine. Its existing wake-word/VAD and explicit-consent Android SpeechRecognizer fallback are unchanged.

## Removed from the active Android build

- Tiny-Swara ONNX inference, Bengali frontend and session lifecycle.
- Mithi Tiny ONNX/Safetensors inference, multilingual phonemizer and English G2P frontend.
- eSpeak NG native phonemizer and its host/Android build steps.
- TTS model asset bundling, native-runtime APK verification, model-only CI tests and model license payloads.

The historical source snapshot under `migration/source-snapshot/` is retained as recovery/audit material; it is not compiled or packaged by the active root Android project.

## Device acceptance still required

Android system voice availability and quality depend on the TTS engine and language packs installed on the target phone. In particular, Bengali offline voice availability must be checked on the Infinix HOT 11S / Android 11. If the phone has no installed offline Bengali voice, DEADSHOT must report that clearly and offer Android's Text-to-Speech settings; it must not download or load a replacement neural TTS model automatically.

Physical-device tests must verify:
- Bengali and English voice availability and intelligibility.
- Speech start/stop, interruption and playback cleanup.
- Narration WAV validity, chunk continuity and stable narrator identity.
- Memory, battery and thermal behavior during longer narration.
