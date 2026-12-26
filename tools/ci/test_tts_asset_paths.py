import unittest
import io
import urllib.error
from unittest.mock import patch
import bundle_tts_assets
from bundle_tts_assets import apk_safe_asset_path, asset_role

class AaptSafeAssetPathTests(unittest.TestCase):
    def test_terminal_gz_is_replaced_without_changing_directory(self):
        self.assertEqual("onnx/decoder.onnx.gzasset", apk_safe_asset_path("onnx/decoder.onnx.gz"))

    def test_non_gzip_asset_paths_are_unchanged(self):
        self.assertEqual("onnx/tiny-swara-int8.onnx", apk_safe_asset_path("onnx/tiny-swara-int8.onnx"))
        self.assertEqual("README.md", apk_safe_asset_path("README.md"))

    def test_only_terminal_gz_suffix_is_rewritten(self):
        self.assertEqual("folder/name.gz.backup", apk_safe_asset_path("folder/name.gz.backup"))


class TransientAssetRetryTests(unittest.TestCase):
    def test_retries_transient_503_then_returns_verified_response(self):
        request = bundle_tts_assets.urllib.request.Request("https://example.invalid/pinned")
        calls = {"count": 0}

        def flaky_urlopen(_request, timeout):
            calls["count"] += 1
            if calls["count"] == 1:
                raise urllib.error.HTTPError("https://example.invalid/pinned", 503, "busy", {}, None)
            return io.BytesIO(b"pinned")

        with patch.object(bundle_tts_assets.urllib.request, "urlopen", side_effect=flaky_urlopen) as urlopen_mock:
            with patch.object(bundle_tts_assets.time, "sleep"):
                with bundle_tts_assets.open_url_with_retries(request, timeout=1) as response:
                    self.assertEqual(b"pinned", response.read())
            self.assertEqual(2, urlopen_mock.call_count)
        self.assertEqual(2, calls["count"])
    def test_does_not_retry_permanent_404(self):
        request = bundle_tts_assets.urllib.request.Request("https://example.invalid/missing")
        calls = {"count": 0}

        def missing(_request, timeout):
            calls["count"] += 1
            raise urllib.error.HTTPError("https://example.invalid/missing", 404, "missing", {}, None)

        with patch.object(bundle_tts_assets.urllib.request, "urlopen", side_effect=missing), patch.object(bundle_tts_assets.time, "sleep"):
            with self.assertRaises(urllib.error.HTTPError):
                bundle_tts_assets.open_url_with_retries(request, timeout=1)
        self.assertEqual(1, calls["count"])

if __name__ == "__main__":
    unittest.main()
