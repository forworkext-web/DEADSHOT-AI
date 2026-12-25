#!/usr/bin/env python3
from __future__ import annotations

import io
import sys
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bundle_tts_assets as bundler


def http_error(status: int) -> urllib.error.HTTPError:
    return urllib.error.HTTPError(
        "https://raw.githubusercontent.com/example/repo/file",
        status,
        "temporary test response",
        {"Retry-After": "0"},
        io.BytesIO(b"temporary"),
    )


class TtsDownloadRetryTests(unittest.TestCase):
    def test_retries_transient_503_and_returns_successful_response(self):
        request = urllib.request.Request("https://example.test/asset")
        success = io.BytesIO(b"pinned asset")
        with patch.object(
            bundler.urllib.request,
            "urlopen",
            side_effect=[http_error(503), success],
        ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
            response = bundler.open_url_with_retries(request, timeout=5)
            with response as stream:
                self.assertEqual(b"pinned asset", stream.read())
        self.assertEqual(2, urlopen.call_count)
        sleep.assert_called_once_with(0.5)

    def test_does_not_retry_permanent_404(self):
        request = urllib.request.Request("https://example.test/missing")
        with patch.object(
            bundler.urllib.request, "urlopen", side_effect=http_error(404)
        ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
            with self.assertRaises(urllib.error.HTTPError):
                bundler.open_url_with_retries(request, timeout=5)
        self.assertEqual(1, urlopen.call_count)
        sleep.assert_not_called()

    def test_stops_after_bounded_transient_retry_budget(self):
        request = urllib.request.Request("https://example.test/throttled")
        with patch.object(
            bundler.urllib.request,
            "urlopen",
            side_effect=[http_error(503) for _ in range(5)],
        ) as urlopen, patch.object(bundler.time, "sleep") as sleep:
            with self.assertRaises(urllib.error.HTTPError):
                bundler.open_url_with_retries(request, timeout=5)
        self.assertEqual(5, urlopen.call_count)
        self.assertEqual(4, sleep.call_count)


if __name__ == "__main__":
    unittest.main(verbosity=2)
