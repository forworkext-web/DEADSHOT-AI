#!/usr/bin/env python3
"""Regression tests for the pinned ONNX Runtime Android local Maven preparer."""
from __future__ import annotations

import hashlib
import importlib.util
import tempfile
import unittest
import zipfile
from pathlib import Path

MODULE_PATH = Path(__file__).with_name("prepare_onnxruntime_android.py")
SPEC = importlib.util.spec_from_file_location("prepare_onnxruntime_android", MODULE_PATH)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class PrepareOnnxRuntimeAndroidTest(unittest.TestCase):
    def make_archive(self, path: Path) -> str:
        prefix = "unusual-upstream-layout/onnxruntime-aar/"
        entries = {
            "classes.jar": b"jar-placeholder",
            "AndroidManifest.xml": b"<manifest/>",
            "jni/arm64-v8a/libonnxruntime.so": b"ort-native-1.27.1",
            "jni/arm64-v8a/libonnxruntime4j_jni.so": b"ort-jni-1.27.1",
            "jni/armeabi-v7a/libonnxruntime.so": b"other-abi",
        }
        with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for name, content in entries.items():
                archive.writestr(prefix + name, content)
        return hashlib.sha256(path.read_bytes()).hexdigest()

    def test_reconstructs_local_maven_aar_from_verified_archive(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "fixture.zip"
            expected = self.make_archive(archive)
            old_sha = MODULE.SHA256
            try:
                MODULE.SHA256 = expected
                aar = MODULE.prepare(root, archive)
            finally:
                MODULE.SHA256 = old_sha

            self.assertTrue(aar.is_file())
            self.assertIn(".ci/maven/com/microsoft/onnxruntime/onnxruntime-android/1.27.1", str(aar))
            with zipfile.ZipFile(aar) as package:
                self.assertEqual(package.read("jni/arm64-v8a/libonnxruntime.so"), b"ort-native-1.27.1")
                self.assertEqual(package.read("jni/arm64-v8a/libonnxruntime4j_jni.so"), b"ort-jni-1.27.1")
                self.assertEqual(package.read("classes.jar"), b"jar-placeholder")
            pom = aar.with_suffix(".pom").read_text(encoding="utf-8")
            self.assertIn("<version>1.27.1</version>", pom)
            self.assertIn("<packaging>aar</packaging>", pom)

    def test_rejects_archive_with_wrong_sha256(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "fixture.zip"
            self.make_archive(archive)
            with self.assertRaises(SystemExit):
                MODULE.prepare(root, archive)

    def test_rejects_archive_path_traversal(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "fixture.zip"
            prefix = "unusual-upstream-layout/onnxruntime-aar/"
            with zipfile.ZipFile(archive, "w") as bundle:
                bundle.writestr(prefix + "AndroidManifest.xml", b"<manifest/>")
                bundle.writestr(prefix + "classes.jar", b"jar-placeholder")
                bundle.writestr(prefix + "jni/arm64-v8a/libonnxruntime.so", b"ort-native")
                bundle.writestr(prefix + "jni/arm64-v8a/libonnxruntime4j_jni.so", b"ort-jni")
                bundle.writestr(prefix + "../../outside.txt", b"bad")
            old_sha = MODULE.SHA256
            try:
                MODULE.SHA256 = hashlib.sha256(archive.read_bytes()).hexdigest()
                with self.assertRaises(SystemExit):
                    MODULE.prepare(root, archive)
            finally:
                MODULE.SHA256 = old_sha


if __name__ == "__main__":
    unittest.main(verbosity=2)
