# Third-party notices

## OpenUltron Android voice lifecycle adaptation

- Upstream project: https://github.com/codeWithNitish01/OpenUltron
- Upstream revision reviewed: `f412cac82da8606dc847585bc82100722e0edec4`
- Adapted source: `android/src-tauri/gen/android/app/src/main/java/com/ultron/phone/VoicePlugin.kt`
- License: Apache License 2.0. The corresponding license text is included at `app/src/main/assets/licenses/OPENULTRON-APACHE-2.0.txt`.
- DEADSHOT's implementation uses Android platform `SpeechRecognizer` and `TextToSpeech`; it does not package OpenUltron binaries or its desktop Python TTS stack.

## Retired TTS dependencies

Tiny-Swara, Mithi Tiny, their ONNX/Safetensors weights, model-specific phonemizers, eSpeak NG native library, NekoSpeak-derived TTS assets and their CI download/build steps have been removed from the active Android implementation. They are not runtime dependencies of DEADSHOT.

## Other packaged components

See `app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt` for the active Tesseract4Android/OCR notices.
