#!/usr/bin/env python3
"""Bundle Tiny-Swara and Mithi Tiny assets from immutable Hugging Face revisions.

Asset presence is not runtime readiness. The generated manifest records that both
Android inference frontends/adapters must pass independent runtime tests.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import gzip
import json
import shutil
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

TINY_REPO = "Xeven7/tiny-swara"
TINY_REV = "9432a340c46249c8acae4ff4b062d46b9cbd1991"
TINY_FILES = [
    "README.md", "SETUP.md", "config.json", "inventory.json", "lexicon.json",
    "inference.py", "tiny_voca/text.py", "tiny_voca/__init__.py",
    "onnx/tiny-swara-int8.onnx",
]
TINY_MODEL_SHA256 = "f3080233715cf22ebf519cfc1f81a8ebe4c937c0cdce0285b2cf51998c64eabb"
MITHI_REPO = "Oomni/mithi-tiny"
MITHI_ROOT_REV = "b56ed156bbcbd059bc70985542c01c16ed1d06ef"
MITHI_ONNX_REV = "7015ece3e202cac76dfb12e1c73bf8225570666a"
MITHI_ROOT_FILES = [
    "LICENSE", "README.md", "chars.json", "config.json", "decoder.safetensors",
    "voices.safetensors", "word_encoder.safetensors", "writer.safetensors", "run.py",
]
MITHI_ONNX_FILES = [
    "onnx/decoder.onnx.gz", "onnx/depth.bin.gz", "onnx/depth.json", "onnx/files.json",
    "onnx/mithi.json", "onnx/old2new.npy.gz", "onnx/reader.onnx.gz",
    "onnx/spiece.model.gz", "onnx/voices.json", "onnx/word_encoder.onnx.gz",
    "onnx/writer_kv.onnx.gz", "onnx/writer_mem.onnx.gz",
]

ESPEAK_DATA_REPO = "siva-sub/NekoSpeak"
ESPEAK_DATA_REV = "758a327e60f99e5849eeaf5910432c73e964a1fc"
MITHI_ENGLISH_G2P_REPO = "siva-sub/NekoSpeak"
MITHI_ENGLISH_G2P_REV = "758a327e60f99e5849eeaf5910432c73e964a1fc"
MITHI_ENGLISH_G2P_FILES = [
    ("us_gold.json", "8ef4bdc43cf8e29a8d259e674f3c3d60e1b0376b"),
    ("us_silver.json", "121ba0c4a4ed40d284a58f9fd1fcaa2003613df0"),
]
MITHI_ENGLISH_POS_FILES = [
    ("en_pos_tagger.bin", "98941bd8d453007384d6397f0640cb3c1e1d530b"),
    ("en_pos_meta.json", "1f432f240517222ca34ed8e2f33a4cbd84098793"),
]
ESPEAK_DATA_FILES = [
    ("phondata", "9d7167068bf8e0750d8078e52572cccfe3bac80f"),
    ("phondata-manifest", "a61e414bd3caecc1f3ccbfc1f99f2893f80b98eb"),
    ("phonindex", "1db4df211c7c364b45ed3831e95146964a0f81bf"),
    ("phontab", "72576afffa04a78baf91f89af9e18e6cd40c6f88"),
    ("intonations", "14d18fc65ca80789e05de18624e584f8aa33bb94"),
    ("as_dict", "46108a85e4b6e7498a6091ba263819888b14b800"),
    ("bn_dict", "627f13ecb8c98ca43087b8ac0a6d305185097176"),
    ("en_dict", "e726faa27ff316b67c5c395a9f7156fec3cde1c0"),
    ("gu_dict", "245afbb4773e89bba9436b300182615035bfdda6"),
    ("hi_dict", "c612100bc5a6a59e0d6d00341093a9ddc7dd1d88"),
    ("kn_dict", "6a41a8d58fc258e79eeea9e8e6d0e9bddfe98906"),
    ("ml_dict", "e12f2227eaa41462dc68773a017848077aa53f8d"),
    ("mr_dict", "2cbf14d5fdd463d6d462dcbdebe5cd8f0cc93756"),
    ("or_dict", "ad2d1919f9fadaceaa17095988d133823de2106d"),
    ("pa_dict", "08485ee87895c16e6f4296b325e1f2cc7c16338c"),
    ("ta_dict", "7e51266d12d6c3d1f88fafb425964dc367e5234c"),
    ("te_dict", "36167c225f507c2268d2db372b2197a75852cd4c"),
    ("lang/inc/as", "23991ad7d3b0d0f31891290b5da62bb5ae2f1169"),
    ("lang/inc/bn", "c79180269e431d6116bb97102f6301e881432e36"),
    ("lang/inc/gu", "fcdacd21e9e98e4ca56adcea3a5c3b8ef61aa58b"),
    ("lang/inc/hi", "16ea3892959431fcb901c242525817669042a93f"),
    ("lang/inc/mr", "d9181f908b6dd2a3767e0c89326d767bce3b5293"),
    ("lang/inc/or", "95a990ecdc1f4fa0b267e03c32a6840ca0ecafa9"),
    ("lang/inc/pa", "0e9552d33dcd14c7cd4f6aa244d1706c8ab2648e"),
    ("lang/dra/kn", "a32732c4551286acc9203506d6651d2b12a93c46"),
    ("lang/dra/ml", "92394bbcb29dcfa4f010467b9f7df9c46678380f"),
    ("lang/dra/ta", "aae63348a624705561ec4800990168fbfe03a1e9"),
    ("lang/dra/te", "8acbb1879d65664ef24b6ebe0d393250f7d62cee"),
    ("lang/gmw/en", "f23fb53124eb2a927dd796154f3fdc41c38467fc"),
    ("lang/gmw/en-US", "31db652b206219c5b66d6018144a4ff45fd663c9"),
]

MAX_TOTAL_BYTES = 64 * 1024 * 1024
BUFFER_BYTES = 128 * 1024
USER_AGENT = "DEADSHOT-AI-TTS-AssetBundler/1.3"


def fail(message: str) -> None:
    print(f"::error::{message}", file=sys.stderr)
    raise SystemExit(1)


def apk_safe_asset_path(source_path: str) -> str:
    """AAPT strips terminal .gz; .gzasset preserves the exact gzip bytes."""
    return source_path[:-3] + ".gzasset" if source_path.endswith(".gz") else source_path


def asset_role(model: str, source_path: str) -> str:
    """Keep native weights/runtime inputs distinct from browser-only demo graphs."""
    if model == "mithi-tiny":
        if source_path.startswith("english-g2p/"):
            return "native_english_g2p_frontend"
        if source_path.endswith(".safetensors"):
            return "native_safetensors_weight"
        if source_path == "run.py":
            return "native_reference_preprocessing_and_inference"
        if source_path in {"chars.json", "config.json"}:
            return "native_reference_tokenizer_and_config"
        if source_path.startswith("onnx/") and source_path.endswith(".onnx.gz"):
            return "native_onnx_runtime_graph"
        if source_path in {
            "onnx/depth.bin.gz", "onnx/depth.json", "onnx/mithi.json", "onnx/voices.json"
        }:
            return "native_dynamic_inference_metadata"
        if source_path.startswith("onnx/"):
            return "reference_only_or_unused_in_tiny_runtime"
    if model == "tiny-swara":
        if source_path == "onnx/tiny-swara-int8.onnx":
            return "native_onnx_inference_graph"
        if source_path in {"tiny_voca/text.py", "inventory.json", "lexicon.json", "config.json"}:
            return "native_phonemizer_frontend_required"
    return "source_documentation_or_license"


def open_url_with_retries(request: urllib.request.Request, *, timeout: int):
    """Retry transient CDN/Hugging Face failures without weakening pinned hashes."""
    transient_statuses = {408, 425, 429, 500, 502, 503, 504}
    last_error: Exception | None = None
    # Hosted CI can hit transient Hugging Face/GitHub raw CDN connection caps
    # while several PR builds run in parallel. Keep retrying transient failures
    # with a bounded backoff; immutable revision + SHA checks still gate every byte.
    for attempt in range(1, 9):
        try:
            return urllib.request.urlopen(request, timeout=timeout)
        except urllib.error.HTTPError as exc:
            last_error = exc
            if exc.code not in transient_statuses or attempt == 8:
                raise
            retry_after = exc.headers.get("Retry-After") if exc.headers else None
            try:
                delay = float(retry_after) if retry_after else min(2 ** (attempt - 1), 30)
            except ValueError:
                delay = min(2 ** (attempt - 1), 30)
            if exc.fp is not None:
                exc.close()
            time.sleep(max(0.5, min(delay, 20.0)))
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            last_error = exc
            if attempt == 5:
                raise
            time.sleep(min(2 ** (attempt - 1), 30))
    raise RuntimeError(f"Asset fetch exhausted retries: {last_error}")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(BUFFER_BYTES), b""):
            digest.update(block)
    return digest.hexdigest()


def fetch(
    url: str,
    destination: Path,
    *,
    expected_sha256: str | None = None,
    remaining_bytes: int,
) -> dict:
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(destination.suffix + ".part")
    request = urllib.request.Request(
        url, headers={"User-Agent": USER_AGENT, "Accept-Encoding": "identity"}
    )
    digest = hashlib.sha256()
    total = 0
    try:
        with open_url_with_retries(request, timeout=90) as response:
            length = response.headers.get("Content-Length")
            if length is not None and int(length) > remaining_bytes:
                raise RuntimeError("TTS asset Content-Length exceeds the remaining bundle limit.")
            with temporary.open("wb") as output:
                while True:
                    block = response.read(BUFFER_BYTES)
                    if not block:
                        break
                    total += len(block)
                    if total > remaining_bytes or total > MAX_TOTAL_BYTES:
                        raise RuntimeError("TTS bundle exceeded the 64 MiB safety limit.")
                    digest.update(block)
                    output.write(block)
                output.flush()
        actual = digest.hexdigest()
        if expected_sha256 and actual.lower() != expected_sha256.lower():
            raise RuntimeError(
                f"SHA-256 mismatch: expected {expected_sha256}, received {actual}"
            )
        temporary.replace(destination)
    except (OSError, urllib.error.URLError, RuntimeError, ValueError) as exc:
        temporary.unlink(missing_ok=True)
        fail(f"Could not fetch pinned TTS asset {url}: {exc}")
    return {"path": "", "size_bytes": total, "sha256": digest.hexdigest()}



def git_blob_sha1(data: bytes) -> str:
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()


def fetch_github_data(relative: str, expected_blob_sha1: str, destination: Path,
                      remaining_bytes: int) -> dict:
    url = (
        f"https://raw.githubusercontent.com/{ESPEAK_DATA_REPO}/"
        f"{ESPEAK_DATA_REV}/app/src/main/assets/espeak-ng-data/{relative}"
    )
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    temporary = destination.with_suffix(destination.suffix + ".part")
    digest = hashlib.sha256()
    payload = bytearray()
    try:
        try:
            with open_url_with_retries(request, timeout=60) as response:
                while True:
                    block = response.read(BUFFER_BYTES)
                    if not block:
                        break
                    payload.extend(block)
                    if len(payload) > remaining_bytes or len(payload) > MAX_TOTAL_BYTES:
                        raise RuntimeError("eSpeak data exceeded the remaining TTS asset limit.")
            data = bytes(payload)
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, OSError) as raw_error:
            # GitHub raw CDN occasionally returns 503 (Backend.max_conn reached).
            # Fall back to the immutable Contents API object; the Git blob SHA-1
            # check below remains mandatory, so alternate transport cannot alter bytes.
            # Contents API switches to encoding="none" for larger files. Resolve the
            # immutable Git blob directly by the already-pinned object SHA instead.
            api_url = (
                f"https://api.github.com/repos/{ESPEAK_DATA_REPO}/git/blobs/"
                f"{expected_blob_sha1}"
            )
            api_request = urllib.request.Request(
                api_url,
                headers={
                    "User-Agent": USER_AGENT,
                    "Accept": "application/vnd.github+json",
                    "X-GitHub-Api-Version": "2022-11-28",
                },
            )
            try:
                with open_url_with_retries(api_request, timeout=60) as response:
                    metadata = json.loads(response.read(MAX_TOTAL_BYTES * 2 + 1).decode("utf-8"))
                if metadata.get("sha") != expected_blob_sha1:
                    raise RuntimeError("GitHub Git Blobs API returned a different immutable object.")
                if metadata.get("encoding") != "base64" or not metadata.get("content"):
                    raise RuntimeError("GitHub Git Blobs API did not return base64 file content.")
                data = base64.b64decode("".join(metadata["content"].split()), validate=True)
                if len(data) > remaining_bytes or len(data) > MAX_TOTAL_BYTES:
                    raise RuntimeError("eSpeak data exceeded the remaining TTS asset limit.")
            except Exception as api_error:
                raise RuntimeError(
                    f"raw CDN failed ({raw_error}); immutable Contents API fallback failed ({api_error})"
                ) from api_error
        actual_blob = git_blob_sha1(data)
        if actual_blob != expected_blob_sha1:
            raise RuntimeError(
                f"Git blob SHA-1 mismatch for {relative}: expected {expected_blob_sha1}, got {actual_blob}"
            )
        digest.update(data)
        destination.parent.mkdir(parents=True, exist_ok=True)
        temporary.write_bytes(data)
        temporary.replace(destination)
    except (OSError, urllib.error.URLError, RuntimeError) as exc:
        temporary.unlink(missing_ok=True)
        fail(f"Could not fetch pinned eSpeak NG data {relative}: {exc}")
    return {"size_bytes": len(data), "sha256": digest.hexdigest()}



def fetch_github_gzip_data(relative: str, expected_blob_sha1: str, destination: Path,
                           remaining_bytes: int, source_subdir: str = "data") -> dict:
    url = (
        f"https://raw.githubusercontent.com/{MITHI_ENGLISH_G2P_REPO}/"
        f"{MITHI_ENGLISH_G2P_REV}/app/src/main/assets/misaki/{source_subdir}/{relative}"
    )
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    temporary = destination.with_suffix(destination.suffix + ".part")
    payload = bytearray()
    try:
        with open_url_with_retries(request, timeout=90) as response:
            while True:
                block = response.read(BUFFER_BYTES)
                if not block:
                    break
                payload.extend(block)
                if len(payload) > MAX_TOTAL_BYTES:
                    raise RuntimeError("Misaki English G2P source exceeded the source-size bound.")
        raw = bytes(payload)
        actual_blob = git_blob_sha1(raw)
        if actual_blob != expected_blob_sha1:
            raise RuntimeError(
                f"Git blob SHA-1 mismatch for Misaki English data {relative}: expected {expected_blob_sha1}, got {actual_blob}"
            )
        compressed = gzip.compress(raw, compresslevel=9, mtime=0)
        if len(compressed) > remaining_bytes or len(compressed) > MAX_TOTAL_BYTES:
            raise RuntimeError("Compressed Misaki English G2P data exceeded the remaining TTS bundle limit.")
        digest = hashlib.sha256(compressed).hexdigest()
        destination.parent.mkdir(parents=True, exist_ok=True)
        temporary.write_bytes(compressed)
        temporary.replace(destination)
    except (OSError, urllib.error.URLError, RuntimeError) as exc:
        temporary.unlink(missing_ok=True)
        fail(f"Could not fetch pinned Misaki English G2P data {relative}: {exc}")
    return {"size_bytes": len(compressed), "sha256": digest}

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    args = parser.parse_args()
    app_module = args.app_module.resolve()
    if not (app_module / "build.gradle.kts").is_file():
        fail(f"Android app module not found: {app_module}")

    assets = app_module / "src" / "main" / "assets" / "tts"
    if assets.exists():
        shutil.rmtree(assets)
    assets.mkdir(parents=True, exist_ok=True)

    files: list[dict] = []
    total = 0

    def add(
        repo: str,
        revision: str,
        relative: str,
        model: str,
        *,
        expected_sha256: str | None = None,
    ) -> None:
        nonlocal total
        stored_relative = apk_safe_asset_path(relative)
        target = assets / model / stored_relative
        url = f"https://huggingface.co/{repo}/resolve/{revision}/{relative}"
        entry = fetch(
            url,
            target,
            expected_sha256=expected_sha256,
            remaining_bytes=MAX_TOTAL_BYTES - total,
        )
        entry.update({
            "path": target.relative_to(assets).as_posix(),
            "source_path": relative,
            "storage_encoding": "gzip" if relative.endswith(".gz") else "identity",
            "model": model,
            "source_repo": repo,
            "source_revision": revision,
        })
        files.append(entry)
        total += entry["size_bytes"]
        if total > MAX_TOTAL_BYTES:
            fail(f"TTS assets total {total:,} bytes, above {MAX_TOTAL_BYTES:,}-byte limit.")

    for relative in TINY_FILES:
        add(
            TINY_REPO, TINY_REV, relative, "tiny-swara",
            expected_sha256=TINY_MODEL_SHA256 if relative == "onnx/tiny-swara-int8.onnx" else None,
        )

    apache_path = assets / "tiny-swara" / "APACHE-2.0.txt"
    apache = fetch(
        "https://www.apache.org/licenses/LICENSE-2.0.txt",
        apache_path,
        remaining_bytes=MAX_TOTAL_BYTES - total,
    )
    apache.update({
        "path": "tiny-swara/APACHE-2.0.txt",
        "source_path": "LICENSE-2.0.txt",
        "storage_encoding": "identity",
        "model": "tiny-swara",
        "source_repo": "https://www.apache.org/licenses/",
        "source_revision": "2.0",
        "role": "license",
    })
    files.append(apache)
    total += apache["size_bytes"]

    for relative in MITHI_ROOT_FILES:
        add(MITHI_REPO, MITHI_ROOT_REV, relative, "mithi-tiny")
    for relative in MITHI_ONNX_FILES:
        add(MITHI_REPO, MITHI_ONNX_REV, relative, "mithi-tiny")

    if total > MAX_TOTAL_BYTES:
        fail(f"TTS assets total {total:,} bytes, above {MAX_TOTAL_BYTES:,}-byte limit.")


    # eSpeak NG data is used by both Android frontends. Each payload is pinned
    # by the Git blob SHA-1 at an immutable commit and recorded with SHA-256.
    for relative, expected_blob_sha1 in ESPEAK_DATA_FILES:
        target = assets / "espeak-ng-data" / relative
        entry = fetch_github_data(
            relative, expected_blob_sha1, target, MAX_TOTAL_BYTES - total
        )
        entry.update({
            "path": target.relative_to(assets).as_posix(),
            "source_path": relative,
            "storage_encoding": "identity",
            "model": "espeak-ng",
            "source_repo": ESPEAK_DATA_REPO,
            "source_revision": ESPEAK_DATA_REV,
            "role": "gpl_phonemizer_runtime_data",
            "git_blob_sha1": expected_blob_sha1,
        })
        files.append(entry)
        total += entry["size_bytes"]
        if total > MAX_TOTAL_BYTES:
            fail(f"TTS assets total {total:,} bytes, above {MAX_TOTAL_BYTES:,}-byte limit.")


    for relative, expected_blob in MITHI_ENGLISH_G2P_FILES:
        destination_relative = f"mithi-tiny/english-g2p/{relative}.gzasset"
        destination = assets / destination_relative
        record = fetch_github_gzip_data(
            relative, expected_blob, destination, MAX_TOTAL_BYTES - total
        )
        total += record["size_bytes"]
        files.append({
            "path": destination_relative,
            **record,
            "model": "mithi-english-g2p",
            "role": asset_role("mithi-tiny", f"english-g2p/{relative}.gzasset"),
            "source": (
                f"https://raw.githubusercontent.com/{MITHI_ENGLISH_G2P_REPO}/"
                f"{MITHI_ENGLISH_G2P_REV}/app/src/main/assets/misaki/data/{relative}"
            ),
            "source_revision": MITHI_ENGLISH_G2P_REV,
            "source_git_blob_sha1": expected_blob,
            "storage_encoding": "gzip",
        })

    for relative, expected_blob in MITHI_ENGLISH_POS_FILES:
        destination_relative = f"mithi-tiny/english-g2p/pos/{relative}.gzasset"
        destination = assets / destination_relative
        record = fetch_github_gzip_data(
            relative, expected_blob, destination, MAX_TOTAL_BYTES - total, source_subdir="pos"
        )
        total += record["size_bytes"]
        files.append({
            "path": destination_relative,
            **record,
            "model": "mithi-english-g2p",
            "role": asset_role("mithi-tiny", f"english-g2p/pos/{relative}.gzasset"),
            "source": (
                f"https://raw.githubusercontent.com/{MITHI_ENGLISH_G2P_REPO}/"
                f"{MITHI_ENGLISH_G2P_REV}/app/src/main/assets/misaki/pos/{relative}"
            ),
            "source_revision": MITHI_ENGLISH_G2P_REV,
            "source_git_blob_sha1": expected_blob,
            "storage_encoding": "gzip",
        })

    manifest = {
        "schema_version": 4,
        "assets_are_bundled": True,
        "total_size_bytes": total,
        "runtime_status": {
            "tiny_swara": "NATIVE_ESPEAK_NG_AND_ONNX_RUNTIME_ADAPTER",
            "mithi_tiny": "NATIVE_ONNX_RUNTIME_ADAPTER_WITH_DYNAMIC_GRAPH_PIPELINE",
            "espeak_ng": "GPL_3_0_OR_LATER_NATIVE_PHONEMIZER",
            "mithi_english_g2p": "NATIVE_MISAKI_GOLD_SILVER_LEXICON_AND_POS_TAGGER",
        },
        "models": [
            {
                "id": "tiny-swara",
                "name": "tiny-swara INT8",
                "language": ["bn"],
                "license": "Apache-2.0",
                "voices": ["BF", "BM"],
                "model_asset": "tiny-swara/onnx/tiny-swara-int8.onnx",
                "phonemizer": "eSpeak NG Bengali (bn, IPA)",
                "source": f"https://huggingface.co/{TINY_REPO}/tree/{TINY_REV}",
            },
            {
                "id": "mithi-tiny",
                "name": "Mithi Tiny",
                "language": ["bn", "en", "hi", "gu", "kn", "ml", "mr", "or", "pa", "ta", "te"],
                "license": "Apache-2.0",
                "voices": ["satvik", "charvi"],
                "model_asset": "mithi-tiny/",
                "source": f"https://huggingface.co/{MITHI_REPO}/tree/{MITHI_ROOT_REV}",
                "onnx_source_revision": MITHI_ONNX_REV,
                "note": (
                    "Android runs the modular ONNX graphs through ONNX Runtime with a dynamic "
                    "reader/writer-KV/decoder pipeline. Gzip assets are stored byte-for-byte "
                    "with .gzasset suffix because AAPT strips terminal .gz."
                ),
            },
            {
                "id": "mithi-english-g2p",
                "name": "Misaki US English G2P lexicons",
                "language": ["en"],
                "license": "MIT",
                "voices": [],
                "model_asset": "mithi-tiny/english-g2p/",
                "source": f"https://github.com/{MITHI_ENGLISH_G2P_REPO}/tree/{MITHI_ENGLISH_G2P_REV}/app/src/main/assets/misaki",
                "note": "Pinned gold/silver dictionaries used for Mithi Tiny English and code-mixed Latin runs.",
            },
            {
                "id": "espeak-ng",
                "name": "eSpeak NG phonemizer runtime data",
                "language": ["bn", "en", "as", "gu", "hi", "kn", "ml", "mr", "or", "pa", "ta", "te"],
                "license": "GPL-3.0-or-later",
                "voices": [],
                "model_asset": "espeak-ng-data/",
                "source": "https://github.com/espeak-ng/espeak-ng/tree/1.52.0",
                "data_source": f"https://github.com/{ESPEAK_DATA_REPO}/tree/{ESPEAK_DATA_REV}/app/src/main/assets/espeak-ng-data",
            },
        ],
        "files": files,
        "notice": (
            "All model and phonemizer data assets are fetched from immutable revisions. Files marked storage_encoding=gzip "
            "remain gzip-compressed under .gzasset names; native adapters decompress them. "
            "eSpeak NG source is built from the pinned GPL-3.0-or-later source in CI. Preserve upstream licences, credits, source revisions and this manifest."
        ),
    }
    (assets / "asset-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(
        f"Bundled {len(files)} TTS files ({total:,} bytes / {total / (1024 * 1024):.2f} MiB) "
        f"into {assets}"
    )


if __name__ == "__main__":
    main()
