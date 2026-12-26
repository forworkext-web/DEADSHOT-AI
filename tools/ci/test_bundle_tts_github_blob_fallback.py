#!/usr/bin/env python3
from __future__ import annotations

import base64
import hashlib
import io
import json
import sys
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bundle_tts_assets as bundler


class FakeResponse(io.BytesIO):
    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()


def http_503() -> urllib.error.HTTPError:
    return urllib.error.HTTPError(
        "https://raw.githubusercontent.com/example/repo/large-file",
        503,
        "Backend.max_conn reached",
        {},
        io.BytesIO(b"temporary"),
    )


# The fallback transport must preserve the exact pinned Git object bytes.
class GithubBlobFallbackTests(unittest.TestCase):
    def test_large_file_fallback_uses_immutable_git_blob_and_verifies_sha(self):
        payload = b"large pinned eSpeak data payload"
        blob_sha = bundler.git_blob_sha1(payload)
        metadata = {
            "sha": blob_sha,
            "encoding": "base64",
            "content": base64.b64encode(payload).decode("ascii")[:12] + "\n" + base64.b64encode(payload).decode("ascii")[12:],
        }
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "gu_dict"
            with patch.object(
                bundler, "open_url_with_retries",
                side_effect=[http_503(), FakeResponse(json.dumps(metadata).encode("utf-8"))]
            ) as open_url:
                result = bundler.fetch_github_data("gu_dict", blob_sha, destination, 1024)
            self.assertEqual(payload, destination.read_bytes())
            self.assertEqual(hashlib.sha256(payload).hexdigest(), result["sha256"])
            self.assertEqual(2, open_url.call_count)
            self.assertIn(f"/git/blobs/{blob_sha}", open_url.call_args_list[1].args[0].full_url)

    # A successful transport fallback must never bypass the pinned object digest.
    def test_blob_fallback_rejects_bytes_that_do_not_match_pinned_git_object(self):
        expected_payload = b"the expected immutable object"
        wrong_payload = b"different bytes"
        expected_sha = bundler.git_blob_sha1(expected_payload)
        metadata = {
            "sha": expected_sha,
            "encoding": "base64",
            "content": base64.b64encode(wrong_payload).decode("ascii"),
        }
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "gu_dict"
            def raise_failure(message: str) -> None:
                raise RuntimeError(message)

            with patch.object(
                bundler, "open_url_with_retries",
                side_effect=[http_503(), FakeResponse(json.dumps(metadata).encode("utf-8"))]
            ), patch.object(bundler, "fail", side_effect=raise_failure) as fail:
                with self.assertRaisesRegex(RuntimeError, "Git blob SHA-1 mismatch"):
                    bundler.fetch_github_data("gu_dict", expected_sha, destination, 1024)
            fail.assert_called_once()
            self.assertFalse(destination.exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
