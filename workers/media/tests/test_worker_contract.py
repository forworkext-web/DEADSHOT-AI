import os
import tempfile
import unittest
from pathlib import Path

os.environ.setdefault("DEADSHOT_WORK_ROOT", tempfile.mkdtemp(prefix="deadshot-media-test-"))
os.environ.setdefault("CELERY_BROKER_URL", "memory://")
os.environ.setdefault("CELERY_RESULT_BACKEND", "cache+memory://")

from app.tasks import ALLOWED, ROOT, _job_dir, _safe_job_file, _render_otio

class MediaWorkerContractTests(unittest.TestCase):
    def test_allowlist_is_bounded(self):
        self.assertEqual(ALLOWED, {"inspect_media", "detect_scenes", "transcribe", "validate_timeline", "render_blender", "transcode", "render_timeline", "denoise_audio", "natron_render", "image_inspect", "image_convert", "vmaf_compare", "ocr_image", "validate_subtitles"})

    def test_worker_capability_signature_is_verified(self):
        import hashlib
        import hmac
        import time
        from starlette.requests import Request
        from app.security import verify_headers
        secret = "test-secret-0123456789abcdef0123456789abcdef"
        os.environ["DEADSHOT_WORKER_SECRET"] = secret
        timestamp = str(int(time.time()))
        path = "/v1/tools"
        message = f"{timestamp}.GET.{path}.0".encode()
        signature = hmac.new(secret.encode(), message, hashlib.sha256).hexdigest()
        request = Request({
            "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1",
            "method": "GET", "scheme": "https", "path": path, "raw_path": path.encode(),
            "query_string": b"", "root_path": "", "headers": [
                (b"x-deadshot-timestamp", timestamp.encode()),
                (b"x-deadshot-signature", signature.encode())
            ], "client": ("127.0.0.1", 12345), "server": ("worker", 443)
        })
        verify_headers(request)

    def test_worker_capability_signature_rejects_unsigned_request(self):
        from fastapi import HTTPException
        from starlette.requests import Request
        from app.security import verify_headers
        os.environ["DEADSHOT_WORKER_SECRET"] = "test-secret-0123456789abcdef0123456789abcdef"
        request = Request({
            "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1",
            "method": "GET", "scheme": "https", "path": "/v1/tools", "raw_path": b"/v1/tools",
            "query_string": b"", "root_path": "", "headers": [],
            "client": ("127.0.0.1", 12345), "server": ("worker", 443)
        })
        with self.assertRaises(HTTPException):
            verify_headers(request)

    def test_job_path_is_confined(self):
        job = _job_dir("test-job-123")
        self.assertEqual(job.parent, ROOT)

    def test_invalid_job_ids_rejected(self):
        with self.assertRaises(ValueError):
            _job_dir("../outside")

    def test_media_reference_cannot_escape_job(self):
        job = _job_dir("path-test")
        fd, name = tempfile.mkstemp()
        os.close(fd)
        outside = Path(name)
        try:
            with self.assertRaises(ValueError):
                _safe_job_file(job, str(outside))
        finally:
            outside.unlink(missing_ok=True)

    def test_rnnoise_pcm_frame_padding_uses_real_zero_bytes(self):
        from app.tasks import _pad_pcm_frame
        frame = _pad_pcm_frame(b"\x01\x02", 8)
        self.assertEqual(frame, b"\x01\x02" + bytes(6))
        self.assertEqual(len(frame), 8)

    def test_rnnoise_partial_frame_is_trimmed_to_original_sample_count(self):
        from app.tasks import _trim_pcm_frame
        processed = bytes(range(16))
        self.assertEqual(_trim_pcm_frame(processed, 6), processed[:6])
        self.assertEqual(len(_trim_pcm_frame(processed, 6)), 6)

    def test_rnnoise_trim_rejects_invalid_original_length(self):
        from app.tasks import _trim_pcm_frame
        with self.assertRaises(ValueError):
            _trim_pcm_frame(bytes(8), 9)

    def test_rnnoise_pcm_frame_rejects_oversized_input(self):
        from app.tasks import _pad_pcm_frame
        with self.assertRaises(ValueError):
            _pad_pcm_frame(bytes(9), 8)

    def test_subtitle_validation_emits_a_valid_report_artifact(self):
        import json
        from app.tasks import run_media_job
        job = _job_dir("subtitle-valid-test")
        source = job / "valid.srt"
        source.write_text(
            "1\n00:00:00,000 --> 00:00:01,000\nFirst line\n\n"
            "2\n00:00:01,100 --> 00:00:02,000\nSecond line\n",
            encoding="utf-8"
        )
        result = run_media_job.run("subtitle-valid-test", "validate_subtitles", "valid.srt", {"media_duration_ms": 2500})
        report = json.loads(Path(result["artifacts"][0]).read_text(encoding="utf-8"))
        self.assertTrue(report["valid"])
        self.assertEqual(report["cue_count"], 2)

    def test_subtitle_validation_flags_overlaps_and_empty_cues(self):
        import json
        from app.tasks import run_media_job
        job = _job_dir("subtitle-invalid-test")
        source = job / "invalid.srt"
        source.write_text(
            "1\n00:00:00,000 --> 00:00:02,000\nFirst line\n\n"
            "2\n00:00:01,000 --> 00:00:03,000\n\n",
            encoding="utf-8"
        )
        result = run_media_job.run("subtitle-invalid-test", "validate_subtitles", "invalid.srt", {})
        report = json.loads(Path(result["artifacts"][0]).read_text(encoding="utf-8"))
        self.assertFalse(report["valid"])
        self.assertTrue(any("overlaps" in error for error in report["errors"]))
        self.assertTrue(any("empty subtitle text" in error for error in report["errors"]))

    def test_empty_subtitle_file_is_not_reported_as_valid(self):
        import json
        from app.tasks import run_media_job
        job = _job_dir("subtitle-empty-test")
        source = job / "empty.srt"
        source.write_text("", encoding="utf-8")
        result = run_media_job.run("subtitle-empty-test", "validate_subtitles", "empty.srt", {})
        report = json.loads(Path(result["artifacts"][0]).read_text(encoding="utf-8"))
        self.assertFalse(report["valid"])
        self.assertEqual(report["cue_count"], 0)
        self.assertTrue(any("no readable cues" in error for error in report["errors"]))

    def test_otio_timeline_renders_a_real_mp4(self):
        import shutil
        import subprocess
        import opentimelineio as otio
        if not shutil.which("ffmpeg") or not shutil.which("toucan-render"):
            self.skipTest("ffmpeg or Toucan renderer unavailable; Docker integration smoke covers the real renderer")
        job = _job_dir("otio-render-test")
        media = job / "source.mp4"
        subprocess.run(["ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i", "testsrc=size=320x180:rate=24", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000", "-t", "1", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", str(media)], check=True)
        timeline = otio.schema.Timeline(name="test")
        track = otio.schema.Track(kind=otio.schema.TrackKind.Video)
        track.append(otio.schema.Clip(
            name="one",
            media_reference=otio.schema.ExternalReference(target_url="source.mp4"),
            source_range=otio.opentime.TimeRange(
                start_time=otio.opentime.RationalTime(0, 24),
                duration=otio.opentime.RationalTime(24, 24)
            )
        ))
        track.append(otio.schema.Gap(duration=otio.opentime.RationalTime(12, 24)))
        timeline.tracks.append(track)
        audio_track = otio.schema.Track(kind=otio.schema.TrackKind.Audio)
        audio_track.append(otio.schema.Clip(
            name="music",
            media_reference=otio.schema.ExternalReference(target_url="source.mp4"),
            source_range=otio.opentime.TimeRange(
                start_time=otio.opentime.RationalTime(0, 24),
                duration=otio.opentime.RationalTime(24, 24)
            )
        ))
        timeline.tracks.append(audio_track)
        timeline_file = job / "test.otio"
        otio.adapters.write_to_file(timeline, str(timeline_file))
        output = job / "output" / "render.mp4"
        output.parent.mkdir(exist_ok=True)
        report = _render_otio(job, timeline_file, output, {"width": 320, "height": 180, "fps": 24})
        self.assertTrue(output.is_file())
        self.assertEqual(report["clips"], 2)
        self.assertEqual(report["tracks_and_stacks"], 3)
        self.assertEqual(report["transitions"], 0)
        self.assertEqual(report["width"], 320)
        self.assertEqual(report["height"], 180)
        self.assertGreater(report["duration_seconds"], 0)

if __name__ == "__main__":
    unittest.main()
