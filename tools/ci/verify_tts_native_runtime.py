#!/usr/bin/env python3
"""Verify the bundled Tiny-Swara/Mithi/eSpeak native TTS runtime in an APK."""

from __future__ import annotations

import argparse
import hashlib
import json
import struct
import sys
import zipfile
from pathlib import Path

EXPECTED_FRONTEND = "54cece4f400be1fbb56c30bbeedbcdcf5d432702e6d8c6389f44fbb79dc4c94b"
EXPECTED_MODELS = {"tiny-swara", "mithi-tiny", "mithi-english-g2p", "espeak-ng"}
TINY_FILES = (
    "tiny-swara/config.json",
    "tiny-swara/inventory.json",
    "tiny-swara/lexicon.json",
    "tiny-swara/onnx/tiny-swara-int8.onnx",
)
ESPEAK_FILES = (
    "espeak-ng-data/phondata",
    "espeak-ng-data/phondata-manifest",
    "espeak-ng-data/phonindex",
    "espeak-ng-data/phontab",
    "espeak-ng-data/intonations",
    "espeak-ng-data/as_dict",
    "espeak-ng-data/bn_dict",
    "espeak-ng-data/en_dict",
    "espeak-ng-data/gu_dict",
    "espeak-ng-data/hi_dict",
    "espeak-ng-data/kn_dict",
    "espeak-ng-data/ml_dict",
    "espeak-ng-data/mr_dict",
    "espeak-ng-data/or_dict",
    "espeak-ng-data/pa_dict",
    "espeak-ng-data/ta_dict",
    "espeak-ng-data/te_dict",
    "espeak-ng-data/lang/inc/as",
    "espeak-ng-data/lang/inc/bn",
    "espeak-ng-data/lang/inc/gu",
    "espeak-ng-data/lang/inc/hi",
    "espeak-ng-data/lang/inc/mr",
    "espeak-ng-data/lang/inc/or",
    "espeak-ng-data/lang/inc/pa",
    "espeak-ng-data/lang/dra/kn",
    "espeak-ng-data/lang/dra/ml",
    "espeak-ng-data/lang/dra/ta",
    "espeak-ng-data/lang/dra/te",
    "espeak-ng-data/lang/gmw/en",
    "espeak-ng-data/lang/gmw/en-US",
)
MITHI_GRAPHS = (
    "mithi-tiny/onnx/reader.onnx.gzasset",
    "mithi-tiny/onnx/word_encoder.onnx.gzasset",
    "mithi-tiny/onnx/writer_mem.onnx.gzasset",
    "mithi-tiny/onnx/writer_kv.onnx.gzasset",
    "mithi-tiny/onnx/decoder.onnx.gzasset",
)
MITHI_METADATA = (
    "mithi-tiny/config.json",
    "mithi-tiny/onnx/mithi.json",
    "mithi-tiny/onnx/voices.json",
    "mithi-tiny/onnx/depth.json",
    "mithi-tiny/onnx/depth.bin.gzasset",
    "mithi-tiny/english-g2p/us_gold.json.gzasset",
    "mithi-tiny/english-g2p/us_silver.json.gzasset",
    "mithi-tiny/english-g2p/pos/en_pos_tagger.bin.gzasset",
    "mithi-tiny/english-g2p/pos/en_pos_meta.json.gzasset",
)


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True)
    args = parser.parse_args()
    apk = Path(args.apk)
    if not apk.is_file():
        fail(f"APK does not exist: {apk}")

    with zipfile.ZipFile(apk) as archive:
        names = set(archive.namelist())
        native_path = "lib/arm64-v8a/libdeadshot_espeak.so"
        for required in (
            native_path,
            "assets/licenses/ESPEAK-NG-GPL-3.0.txt",
            "assets/licenses/ESPEAK-NG-SOURCE.txt",
            "assets/licenses/NEKOSPEAK-MIT.txt",
            "assets/licenses/TINY-SWARA-APACHE-2.0.txt",
            "assets/tts/mithi-tiny/LICENSE",
            "assets/tts/asset-manifest.json",
        ):
            if required not in names:
                fail(f"APK is missing required native TTS payload: {required}")

        native = archive.read(native_path)
        if len(native) < 64 or native[:4] != b"\x7fELF":
            fail("libdeadshot_espeak.so is not a valid ELF shared library.")
        if struct.unpack_from("<H", native, 18)[0] != 183:
            fail("libdeadshot_espeak.so is not compiled for arm64-v8a.")

        gpl = archive.read("assets/licenses/ESPEAK-NG-GPL-3.0.txt").decode("utf-8", "replace")
        source_notice = archive.read("assets/licenses/ESPEAK-NG-SOURCE.txt").decode("utf-8", "replace")
        if "GNU GENERAL PUBLIC LICENSE" not in gpl or "Version 3" not in gpl:
            fail("The eSpeak NG GPL-3.0 license text is missing or invalid.")
        if "4870adfa25b1a32b4361592f1be8a40337c58d6c" not in source_notice:
            fail("The exact eSpeak NG corresponding-source commit is not disclosed.")
        tiny_license = archive.read("assets/licenses/TINY-SWARA-APACHE-2.0.txt").decode("utf-8", "replace")
        mithi_license = archive.read("assets/tts/mithi-tiny/LICENSE").decode("utf-8", "replace")
        if "Apache License" not in tiny_license or "Version 2.0" not in tiny_license:
            fail("Tiny-Swara Apache-2.0 license notice is missing.")
        if "Apache License" not in mithi_license or "Version 2.0" not in mithi_license:
            fail("Mithi Tiny Apache-2.0 license notice is missing.")

        manifest_path = "assets/tts/asset-manifest.json"
        manifest = json.loads(archive.read(manifest_path))
        if manifest.get("schema_version", 0) < 4:
            fail("TTS asset manifest schema does not include the native phonemizer assets.")
        models = {item.get("id") for item in manifest.get("models", [])}
        if not EXPECTED_MODELS.issubset(models):
            fail(f"TTS manifest is missing models: {sorted(EXPECTED_MODELS - models)}")
        runtime = manifest.get("runtime_status", {})
        if runtime.get("tiny_swara") != "NATIVE_ESPEAK_NG_AND_ONNX_RUNTIME_ADAPTER":
            fail("Tiny-Swara is not marked as a native frontend/runtime.")
        if runtime.get("mithi_tiny") != "NATIVE_ONNX_RUNTIME_ADAPTER_WITH_DYNAMIC_GRAPH_PIPELINE":
            fail("Mithi Tiny is not marked as a native dynamic ONNX runtime.")
        if runtime.get("espeak_ng") != "GPL_3_0_OR_LATER_NATIVE_PHONEMIZER":
            fail("eSpeak NG native phonemizer status is missing.")
        if runtime.get("mithi_english_g2p") != "NATIVE_MISAKI_GOLD_SILVER_LEXICON_AND_POS_TAGGER":
            fail("Mithi Tiny Misaki English lexicon runtime status is missing.")
        lexicon_model = next((item for item in manifest.get("models", []) if item.get("id") == "mithi-english-g2p"), None)
        if not lexicon_model or lexicon_model.get("license") != "MIT":
            fail("Misaki English lexicon MIT provenance is missing from the manifest.")

        records = {item.get("path"): item for item in manifest.get("files", [])}
        for relative in MITHI_METADATA:
            if "/english-g2p/" in relative:
                record = records.get(relative, {})
                if record.get("model") != "mithi-english-g2p" or record.get("role") != "native_english_g2p_frontend":
                    fail(f"Misaki English frontend asset provenance is incorrect: {relative}")

        required = TINY_FILES + ESPEAK_FILES + MITHI_GRAPHS + MITHI_METADATA
        for relative in required:
            apk_path = "assets/tts/" + relative
            if apk_path not in names:
                fail(f"APK is missing TTS asset: {apk_path}")
            record = records.get(relative)
            if not record:
                fail(f"TTS asset is not indexed in the manifest: {relative}")
            payload = archive.read(apk_path)
            if len(payload) != record.get("size_bytes"):
                fail(f"TTS asset size mismatch: {relative}")
            digest = hashlib.sha256(payload).hexdigest()
            if digest != record.get("sha256"):
                fail(f"TTS asset SHA-256 mismatch: {relative}")

        for relative in MITHI_GRAPHS + (
            "mithi-tiny/onnx/depth.bin.gzasset",
            "mithi-tiny/english-g2p/us_gold.json.gzasset",
            "mithi-tiny/english-g2p/us_silver.json.gzasset",
            "mithi-tiny/english-g2p/pos/en_pos_tagger.bin.gzasset",
            "mithi-tiny/english-g2p/pos/en_pos_meta.json.gzasset",
        ):
            if not archive.read("assets/tts/" + relative).startswith(b"\x1f\x8b"):
                fail(f"Mithi compressed runtime asset is not valid gzip data: {relative}")

        config = json.loads(archive.read("assets/tts/tiny-swara/config.json"))
        if config.get("model", {}).get("vocab_size") != 77:
            fail("Tiny-Swara checkpoint vocabulary is not 77 tokens.")
        if config.get("frontend_fingerprint") != EXPECTED_FRONTEND:
            fail("Tiny-Swara frontend fingerprint does not match the pinned adapter.")
        inventory = json.loads(archive.read("assets/tts/tiny-swara/inventory.json"))
        if inventory.get("voice") != "bn" or not inventory.get("consonants") or not inventory.get("vowels"):
            fail("Tiny-Swara Bengali phone inventory is incomplete.")
        lexicon = json.loads(archive.read("assets/tts/tiny-swara/lexicon.json"))
        if not lexicon:
            fail("Tiny-Swara Bengali/English pronunciation lexicon is empty.")

    print(
        "Verified APK contains the arm64 eSpeak NG JNI library, GPL/source notices, "
        "SHA-256 indexed Bengali/multilingual voice data, Tiny-Swara 77-token frontend "
        "and all Mithi Tiny dynamic ONNX graphs."
    )


if __name__ == "__main__":
    main()
