# Tiny-Swara and Mithi Tiny — native adapter acceptance

The APK asset bundler downloads immutable model revisions and BundledTtsAssets
verifies exact manifest sizes and SHA-256 before copying selected assets to
private storage. Asset presence is not native inference readiness.

## Current implementation increment

- TinySwaraOnnxRuntime now implements the published six-input ONNX tensor
  contract, CPU session limits, 24 kHz mono PCM16 WAV output, SHA-256 and
  MediaPlayer playback. It deliberately receives a Bengali phonemizer through
  an interface; the real Android eSpeak NG frontend is not yet wired.
- MithiTinyAssetPolicy and the bundler manifest explicitly mark Safetensors
  as native weights, run.py/config/chars as native reference inputs, and
  every published Mithi ONNX graph as browser-demo-only. No Mithi native
  model execution is implemented yet.
- These pieces are incremental integration work, not a production-ready
  TTS engine.

## Tiny-Swara requirements

The upstream inference path requires Bengali phonemization (eSpeak NG using
the Bengali IPA mode), text normalization, lexicon/inventory handling,
phoneme/stress token construction and the ONNX model invocation. The current
APK contains the ONNX model and supporting data, but the app does not yet ship
a verified Android eSpeak NG frontend or the Kotlin/JNI ONNX adapter. Therefore
Tiny-Swara remains not production-ready.

## Mithi Tiny requirements

Mithi Tiny's published ONNX files are a collection of browser/demo graphs,
not a single drop-in TTS model. Native inference needs the exact tokenizer and
pre/post-processing, model graph order, recurrent/state tensor handling,
speaker selection, audio framing and output conversion for all supported
languages. The current Android app does not implement that complete pipeline or execute the Safetensors weights. A policy now prevents browser-demo ONNX graphs from being selected as native model weights. Therefore Mithi Tiny remains not production-ready.

## Release gate

Do not route Creator Studio narration to either model until:
1. The exact upstream preprocessing/runtime pipeline is ported and reviewed.
2. Android JNI/native dependencies and their licenses are approved for APK
   distribution.
3. Golden text/audio fixtures pass deterministic phoneme, tensor-shape,
   duration and audio-decoding checks.
4. Bengali and code-mixed samples pass listening/quality checks.
5. Peak memory, latency, cancellation and repeated-run cleanup are measured
   on the Infinix HOT 11S (Android 11, 6 GB RAM).

The existing Android system TTS route remains a fallback only; it must not be
reported as Tiny-Swara or Mithi Tiny synthesis.
