#!/usr/bin/env python3
"""Verify the final APK is lean and its bundled model assets are intact."""
from __future__ import annotations
import argparse
import hashlib
import json
import sys
import zipfile
from pathlib import Path, PurePosixPath

MAX_APK_BYTES = 900 * 1024 * 1024
MAX_OFFLINE_AUDIO_BYTES = 140 * 1024 * 1024
REQUIRED = [
    "AndroidManifest.xml", "classes.dex",
    "assets/audio/deadshot-keywords.txt", "assets/audio/deadshot-keywords-manifest.json",
    "assets/audio/models/wake-word/deadshot-en/model-manifest.json",
    "assets/audio/models/wake-word/deadshot-en/encoder-epoch-12-avg-2-chunk-16-left-64.onnx",
    "assets/audio/models/wake-word/deadshot-en/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
    "assets/audio/models/wake-word/deadshot-en/joiner-epoch-12-avg-2-chunk-16-left-64.onnx",
    "assets/audio/models/wake-word/deadshot-en/tokens.txt",
    "assets/audio/models/whisper-tiny/model-manifest.json",
    "assets/audio/models/whisper-tiny/tiny-encoder.int8.onnx",
    "assets/audio/models/whisper-tiny/tiny-decoder.int8.onnx",
    "assets/audio/models/whisper-tiny/tiny-tokens.txt",
    "assets/audio/models/vad/model-manifest.json",
    "assets/audio/models/vad/silero_vad.onnx",
    "assets/licenses/OPENAI-WHISPER-MIT-LICENSE.txt",
    "assets/licenses/SHERPA-ONNX-APACHE-2.0-LICENSE.txt",
    "assets/licenses/OPENULTRON-APACHE-2.0.txt",
    "lib/arm64-v8a/libai-chat.so", "lib/arm64-v8a/libggml.so",
    "lib/arm64-v8a/libggml-base.so", "lib/arm64-v8a/libggml-cpu-android_armv8.0_1.so",
    "lib/arm64-v8a/libllama.so", "lib/arm64-v8a/libllama-common.so",
    "lib/arm64-v8a/libsherpa-onnx-jni.so",
    "lib/arm64-v8a/libsherpa-onnx-c-api.so", "lib/arm64-v8a/libonnxruntime.so",
]


def find_non_android_sherpa_assets(names: set[str]) -> list[str]:
    """Find foreign-platform sherpa native resources at any APK path depth."""
    platforms = ("osx-", "win-", "linux-")
    matches = []
    for name in names:
        parts = PurePosixPath(name).parts
        for index in range(len(parts) - 2):
            if (
                parts[index] == "sherpa-onnx"
                and parts[index + 1] == "native"
                and parts[index + 2].lower().startswith(platforms)
            ):
                matches.append(name)
                break
    return sorted(matches)

def fail(message: str) -> None:
    print(f"::error::{message}", file=sys.stderr)
    raise SystemExit(1)

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True, type=Path)
    args = parser.parse_args()
    apk = args.apk.resolve()
    if not apk.is_file():
        fail(f"APK does not exist: {apk}")
    if apk.stat().st_size > MAX_APK_BYTES:
        fail(f"APK is {apk.stat().st_size:,} bytes; lean-build limit is {MAX_APK_BYTES:,} bytes.")
    try:
        with zipfile.ZipFile(apk) as archive:
            names = set(archive.namelist())
            retired_tts = sorted(
                name for name in names
                if name.startswith("assets/tts/")
                or "tiny-swara" in name.lower()
                or "mithi-tiny" in name.lower()
                or "espeak" in name.lower()
            )
            if retired_tts:
                fail("Retired neural TTS assets/native binaries must not be packaged: " +
                     ", ".join(retired_tts[:12]))
            missing = [name for name in REQUIRED if name not in names]
            if missing:
                fail("APK is missing required files: " + ", ".join(missing))
            gguf = sorted(name for name in names if name.lower().endswith(".gguf"))
            if gguf:
                fail("No GGUF model weights may be embedded in the APK; Qwen3-1.7B weights are downloaded on demand and must not be embedded: " + ", ".join(gguf[:8]))
            wake_keywords = archive.read("assets/audio/deadshot-keywords.txt").decode("utf-8")
            wake_manifest = json.loads(archive.read("assets/audio/deadshot-keywords-manifest.json"))
            expected_archive_sha256 = "f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a"
            if wake_manifest.get("phrase") != "DEADSHOT" or wake_manifest.get("tokens_type") != "bpe":
                fail("Bundled wake-word configuration is not a DEADSHOT BPE keyword.")
            if wake_manifest.get("model_archive_sha256") != expected_archive_sha256:
                fail("Bundled DEADSHOT keyword was not generated from the pinned KWS archive.")
            expected_keyword = " ".join(wake_manifest.get("token_pieces", []))
            if wake_keywords.strip() != expected_keyword:
                fail("Bundled DEADSHOT keyword text does not match its generation manifest.")
            if hashlib.sha256(wake_keywords.encode("utf-8")).hexdigest() != wake_manifest.get("keyword_file_sha256"):
                fail("Bundled DEADSHOT keyword file SHA-256 does not match its manifest.")
            if not wake_manifest.get("bpe_model_sha256") or not wake_manifest.get("tokens_sha256"):
                fail("Bundled DEADSHOT keyword manifest is missing tokenizer provenance.")

            offline_audio_bytes = 0
            wake_model_manifest = json.loads(
                archive.read("assets/audio/models/wake-word/deadshot-en/model-manifest.json")
            )
            if (wake_model_manifest.get("model_id") != "deadshot-en-zipformer2"
                    or wake_model_manifest.get("archive_sha256") != expected_archive_sha256):
                fail("Bundled Wake Word model manifest does not match the pinned model archive.")
            for item in wake_model_manifest.get("files", []):
                relative = "assets/audio/models/wake-word/deadshot-en/" + str(item.get("file", ""))
                if relative not in names:
                    fail("Wake Word model file is missing: " + relative)
                data = archive.read(relative)
                offline_audio_bytes += len(data)
                if len(data) != int(item.get("size_bytes", -1)) or hashlib.sha256(data).hexdigest() != item.get("sha256"):
                    fail("Wake Word model asset integrity mismatch: " + relative)

            whisper_manifest = json.loads(
                archive.read("assets/audio/models/whisper-tiny/model-manifest.json")
            )
            if whisper_manifest.get("model_id") != "sherpa-whisper-tiny-int8":
                fail("Bundled Whisper manifest has an unexpected model ID.")
            for item in whisper_manifest.get("files", []):
                relative = "assets/audio/models/whisper-tiny/" + str(item.get("file", ""))
                if relative not in names:
                    fail("Whisper model file is missing: " + relative)
                data = archive.read(relative)
                offline_audio_bytes += len(data)
                if len(data) != int(item.get("size_bytes", -1)) or hashlib.sha256(data).hexdigest() != item.get("sha256"):
                    fail("Whisper model asset integrity mismatch: " + relative)

            vad_manifest = json.loads(archive.read("assets/audio/models/vad/model-manifest.json"))
            vad_path = "assets/audio/models/vad/" + str(vad_manifest.get("file", ""))
            if vad_manifest.get("model_id") != "silero-vad-v4-16khz" or vad_path not in names:
                fail("Bundled Silero VAD manifest or model is missing.")
            vad_data = archive.read(vad_path)
            offline_audio_bytes += len(vad_data)
            if (len(vad_data) != int(vad_manifest.get("size_bytes", -1))
                    or hashlib.sha256(vad_data).hexdigest() != vad_manifest.get("sha256")):
                fail("Bundled Silero VAD model failed its manifest integrity check.")
            if offline_audio_bytes > MAX_OFFLINE_AUDIO_BYTES:
                fail("Bundled offline voice payload exceeds the 140 MiB safety limit.")

            foreign_native = sorted(
                set(find_non_android_sherpa_assets(names))
                | {name for name in names if name.lower().endswith((".dll", ".dylib"))}
            )
            if foreign_native:
                fail("Desktop sherpa/native binaries must not be packaged in the Android APK: " +
                     ", ".join(foreign_native[:12]))
            native_abis = {name.split("/")[1] for name in names
                           if name.startswith("lib/") and len(name.split("/")) > 2}
            if native_abis != {"arm64-v8a"}:
                fail(f"Unexpected native ABI payloads for the target phone: {sorted(native_abis)}")

            # GGML CPU backends are loaded dynamically by scanning nativeLibraryDir.
            # They must exist in the APK and use legacy extraction packaging so
            # Android installs them as real files instead of leaving them only
            # as uncompressed ZIP entries in the APK.
            cpu_backends = sorted(
                name for name in names
                if name.startswith("lib/arm64-v8a/libggml-cpu-") and name.endswith(".so")
            )
            if not cpu_backends:
                fail("APK has no arm64-v8a dynamic GGML CPU backend plugins.")
            stored_native = sorted(
                info.filename for info in archive.infolist()
                if info.filename.startswith("lib/arm64-v8a/") and info.filename.endswith(".so")
                and info.compress_type == zipfile.ZIP_STORED
            )
            if stored_native:
                fail(
                    "Native .so files are stored uncompressed in the APK and may not be extracted "
                    "for GGML directory scanning. Set packaging.jniLibs.useLegacyPackaging = true. "
                    "Stored entries: " + ", ".join(stored_native[:8])
                )
            print(f"APK verification passed: {apk.stat().st_size:,} bytes; "
                  f"{offline_audio_bytes:,} verified offline audio bytes; "
                  f"native ABI={','.join(sorted(native_abis))}; no bundled TTS model or GGUF weights.")
    except zipfile.BadZipFile:
        fail("Generated APK is not a valid ZIP/APK archive.")

if __name__ == "__main__":
    main()
