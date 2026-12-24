#!/usr/bin/env python3
"""Retry policy tests for the pinned offline voice asset downloader."""
from __future__ import annotations

import hashlib
import io
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest.mock import patch

import bundle_offline_voice_assets as bundler


class FakeResponse(io.BytesIO):
    def __init__(self, payload: bytes):
        super().__init__(payload)
        self.headers = {"Content-Length": str(len(payload))}

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()


class OfflineVoiceDownloadRetryTests(unittest.TestCase):
    def test_retries_http_504_then_verifies_the_pinned_bytes(self):
        payload = b"verified offline voice model"
        transient = urllib.error.HTTPError(
            "https://example.invalid/model", 504, "Gateway Timeout", None, None
        )
        response = FakeResponse(payload)

        with tempfile.TemporaryDirectory() as temporary:
            target = Path(temporary) / "model.bin"
            with patch.object(
                bundler.urllib.request, "urlopen", side_effect=[transient, response]
            ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
                bundler.download_pinned(
                    "https://example.invalid/model",
                    target,
                    len(payload),
                    hashlib.sha256(payload).hexdigest(),
                )

            self.assertEqual(payload, target.read_bytes())
            self.assertEqual(2, urlopen.call_count)
            sleep.assert_called_once_with(5)

    def test_does_not_retry_permanent_http_404(self):
        missing = urllib.error.HTTPError(
            "https://example.invalid/model", 404, "Not Found", None, None
        )
        with tempfile.TemporaryDirectory() as temporary:
            target = Path(temporary) / "model.bin"
            with patch.object(
                bundler.urllib.request, "urlopen", side_effect=missing
            ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
                with self.assertRaises(urllib.error.HTTPError):
                    bundler.download_pinned(
                        "https://example.invalid/model", target, 4, "0" * 64
                    )
            urlopen.assert_called_once()
            sleep.assert_not_called()
            self.assertFalse(target.exists())

    def test_does_not_retry_integrity_mismatch(self):
        payload = b"wrong bytes"
        with tempfile.TemporaryDirectory() as temporary:
            target = Path(temporary) / "model.bin"
            with patch.object(
                bundler.urllib.request, "urlopen", return_value=FakeResponse(payload)
            ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
                with self.assertRaisesRegex(RuntimeError, "Integrity verification failed"):
                    bundler.download_pinned(
                        "https://example.invalid/model", target, len(payload), "0" * 64
                    )
            urlopen.assert_called_once()
            sleep.assert_not_called()
            self.assertFalse(target.exists())


if __name__ == "__main__":
    unittest.main()
