import os
import tempfile
import unittest
from pathlib import Path

os.environ.setdefault("DEADSHOT_WORK_ROOT", tempfile.mkdtemp(prefix="deadshot-media-test-"))
os.environ.setdefault("CELERY_BROKER_URL", "memory://")
os.environ.setdefault("CELERY_RESULT_BACKEND", "cache+memory://")

from app.tasks import ALLOWED, ROOT, _job_dir

class MediaWorkerContractTests(unittest.TestCase):
    def test_allowlist_is_bounded(self):
        self.assertEqual(ALLOWED, {"inspect_media", "detect_scenes", "transcribe", "validate_timeline", "render_blender", "transcode", "render_timeline", "denoise_audio", "natron_render", "image_inspect", "image_convert", "vmaf_compare", "ocr_image", "validate_subtitles"})

    def test_job_path_is_confined(self):
        job = _job_dir("test-job-123")
        self.assertEqual(job.parent, ROOT)

    def test_invalid_job_ids_rejected(self):
        with self.assertRaises(ValueError):
            _job_dir("../outside")

if __name__ == "__main__":
    unittest.main()
