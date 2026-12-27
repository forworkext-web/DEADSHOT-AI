#!/usr/bin/env python3
"""Prepare the exact ONNX Runtime Android 1.27.1 AAR used by sherpa-onnx 1.13.5.

The upstream sherpa release embeds ORT 1.27.1, while Maven Central publishes
onnxruntime-android 1.27.0 for this release line. The upstream ORT Android
release archive contains the matching 1.27.1 native libraries and Java/AAR
metadata assembled by the upstream release workflow. Verify its immutable
GitHub release digest before exposing it through a local Maven repository.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import shutil
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

VERSION = "1.27.1"
URL = "https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.27.1/onnxruntime-android-1.27.1.zip"
SHA256 = "defade26209f72cf4fa9769b18052c842833d6bef12924595d26f03b995548ca"
ARCHIVE_ROOT = f"onnxruntime-android-{VERSION}"
MAX_ARCHIVE_BYTES = 80 * 1024 * 1024
REQUIRED_FILES = (
    "classes.jar",
    "AndroidManifest.xml",
    "jni/arm64-v8a/libonnxruntime.so",
    "jni/arm64-v8a/libonnxruntime4j_jni.so",
)


def fail(message: str) -> None:
    print(f"::error::{message}", file=sys.stderr)
    raise SystemExit(1)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(destination: Path) -> None:
    request = urllib.request.Request(
        URL,
        headers={"User-Agent": "DEADSHOT-AI-ORT-Android-Preparer/1.0"},
    )
    last_error: Exception | None = None
    for attempt in range(1, 4):
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                length = response.headers.get("Content-Length")
                if length and int(length) > MAX_ARCHIVE_BYTES:
                    raise RuntimeError("Upstream archive exceeds the configured size limit.")
                total = 0
                with destination.open("wb") as output:
                    while True:
                        chunk = response.read(1024 * 1024)
                        if not chunk:
                            break
                        total += len(chunk)
                        if total > MAX_ARCHIVE_BYTES:
                            raise RuntimeError("Upstream archive exceeded the configured size limit.")
                        output.write(chunk)
            actual = sha256_file(destination)
            if actual != SHA256:
                raise RuntimeError(f"SHA-256 mismatch: expected {SHA256}, received {actual}")
            return
        except (OSError, urllib.error.URLError, RuntimeError, ValueError) as exc:
            last_error = exc
            destination.unlink(missing_ok=True)
            if attempt < 3:
                continue
    fail(f"Unable to fetch pinned ONNX Runtime {VERSION} archive: {last_error}")


def prepare(repo_root: Path, archive_path: Path | None = None) -> Path:
    repo_root = repo_root.resolve()
    local_repo = repo_root / ".ci" / "maven"
    artifact_dir = local_repo / "com" / "microsoft" / "onnxruntime" / "onnxruntime-android" / VERSION
    artifact_dir.mkdir(parents=True, exist_ok=True)
    aar_path = artifact_dir / f"onnxruntime-android-{VERSION}.aar"
    pom_path = artifact_dir / f"onnxruntime-android-{VERSION}.pom"

    with tempfile.TemporaryDirectory(prefix="deadshot-ort-") as temporary:
        temp = Path(temporary)
        archive = archive_path.resolve() if archive_path else temp / "onnxruntime-android.zip"
        if archive_path:
            actual = sha256_file(archive)
            if actual != SHA256:
                fail(f"Provided archive SHA-256 mismatch: expected {SHA256}, received {actual}")
        else:
            download(archive)

        extract = temp / "extract"
        extract.mkdir()
        try:
            with zipfile.ZipFile(archive) as bundle:
                bad = bundle.testzip()
                if bad:
                    fail(f"ONNX Runtime archive failed CRC validation at {bad}")
                names = bundle.namelist()
                manifests = [name for name in names if name.rstrip("/").endswith("/AndroidManifest.xml") or name == "AndroidManifest.xml"]
                if len(manifests) != 1:
                    fail("Archive must contain exactly one AndroidManifest.xml at the AAR root.")
                aar_root = manifests[0].rsplit("/", 1)[0] if "/" in manifests[0] else ""
                prefix = aar_root + "/" if aar_root else ""
                expected_entries = [prefix + name for name in REQUIRED_FILES]
                missing_entries = [name for name in expected_entries if name not in names]
                if missing_entries:
                    fail("Pinned archive is missing required AAR entries: " + ", ".join(missing_entries))
                for name in names:
                    if not name.startswith(prefix):
                        continue
                    relative = name[len(prefix):]
                    if not relative:
                        continue
                    target = (extract / relative).resolve()
                    if extract.resolve() not in target.parents and target != extract.resolve():
                        fail("Archive contains a path traversal entry.")
                    info = bundle.getinfo(name)
                    if info.is_dir():
                        target.mkdir(parents=True, exist_ok=True)
                    else:
                        target.parent.mkdir(parents=True, exist_ok=True)
                        with bundle.open(info) as source, target.open("wb") as output:
                            shutil.copyfileobj(source, output)
        except (OSError, zipfile.BadZipFile, KeyError) as exc:
            fail(f"Could not safely unpack ONNX Runtime archive: {exc}")

        missing = [name for name in REQUIRED_FILES if not (extract / name).is_file()]
        if missing:
            fail("Pinned ONNX Runtime archive is missing required AAR entries: " + ", ".join(missing))

        temporary_aar = temp / aar_path.name
        with zipfile.ZipFile(temporary_aar, "w", compression=zipfile.ZIP_DEFLATED) as aar:
            for file in sorted(path for path in extract.rglob("*") if path.is_file()):
                aar.write(file, file.relative_to(extract).as_posix())
        with zipfile.ZipFile(temporary_aar) as aar:
            bad = aar.testzip()
            if bad:
                fail(f"Reconstructed AAR failed CRC validation at {bad}")
            missing_aar = [name for name in REQUIRED_FILES if name not in aar.namelist()]
            if missing_aar:
                fail("Reconstructed AAR is missing required entries: " + ", ".join(missing_aar))
        shutil.copy2(temporary_aar, aar_path)

    pom_content = f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.microsoft.onnxruntime</groupId>
  <artifactId>onnxruntime-android</artifactId>
  <version>{VERSION}</version>
  <packaging>aar</packaging>
  <name>ONNX Runtime Android (upstream 1.27.1 native payload)</name>
  <description>Android AAR reconstructed from the SHA-256-pinned upstream ORT Android release archive.</description>
  <licenses><license><name>MIT License</name><url>https://opensource.org/licenses/MIT</url></license></licenses>
</project>
"""
    # Write and verify Maven metadata explicitly: Gradle's Maven resolver will
    # ignore a bare AAR and report the module as missing without this POM.
    temporary_pom = pom_path.with_suffix(".pom.tmp")
    temporary_pom.write_text(pom_content, encoding="utf-8")
    temporary_pom.replace(pom_path)
    if not aar_path.is_file() or not pom_path.is_file() or pom_path.stat().st_size == 0:
        fail("Local Maven ONNX Runtime module is incomplete; both AAR and POM are required.")
    print(f"Prepared local Maven module: {aar_path} + {pom_path} (AAR SHA-256 {sha256_file(aar_path)})")
    return aar_path


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-root", type=Path, default=Path.cwd())
    parser.add_argument("--archive", type=Path, help="Use a pre-downloaded archive; it must match the pinned SHA-256.")
    args = parser.parse_args()
    prepare(args.repo_root, args.archive)


if __name__ == "__main__":
    main()
