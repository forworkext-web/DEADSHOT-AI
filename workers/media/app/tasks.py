import os
import subprocess
from pathlib import Path

from celery import Celery
import opentimelineio as otio
from scenedetect import open_video, SceneManager
from scenedetect.detectors import ContentDetector

ROOT = Path(os.environ.get("DEADSHOT_WORK_ROOT", "/work/jobs")).resolve()
ROOT.mkdir(parents=True, exist_ok=True)
celery_app = Celery("deadshot_media", broker=os.environ.get("CELERY_BROKER_URL", "redis://localhost:6379/0"), backend=os.environ.get("CELERY_RESULT_BACKEND", "redis://localhost:6379/1"))
celery_app.conf.update(task_serializer="json", result_serializer="json", accept_content=["json"], task_track_started=True, task_time_limit=3600, worker_prefetch_multiplier=1)
ALLOWED = {"inspect_media", "detect_scenes", "transcribe", "validate_timeline", "render_blender", "transcode"}
MAX_INPUT_BYTES = 2 * 1024 * 1024 * 1024

def _job_dir(job_id: str) -> Path:
    if not job_id or not all(c in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for c in job_id):
        raise ValueError("Invalid job ID.")
    path = (ROOT / job_id).resolve()
    if ROOT not in path.parents:
        raise ValueError("Invalid job path.")
    path.mkdir(parents=True, exist_ok=True)
    return path

def _run(args: list[str], timeout: int = 3600) -> str:
    completed = subprocess.run(args, check=True, capture_output=True, text=True, timeout=timeout, shell=False)
    return (completed.stdout + "\\n" + completed.stderr)[-12000:]

@celery_app.task(bind=True, name="deadshot.run_media_job")
def run_media_job(self, job_id: str, operation: str, filename: str, options: dict | None = None):
    if operation not in ALLOWED:
        raise ValueError("Operation is not allowlisted.")
    job = _job_dir(job_id)
    source = (job / filename).resolve()
    if job not in source.parents or not source.is_file() or source.stat().st_size > MAX_INPUT_BYTES:
        raise ValueError("Input file is missing, outside the job directory or too large.")
    options = options or {}
    output = job / "output"
    output.mkdir(exist_ok=True)
    result = {"job_id": job_id, "operation": operation, "status": "succeeded", "artifacts": []}
    if operation == "transcode":
        target = output / "render_2k.mp4"
        _run(["ffmpeg", "-y", "-i", str(source), "-vf", "scale=w='min(2560,iw)':h='min(1440,ih)':force_original_aspect_ratio=decrease", "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", str(target)], timeout=3600)
        if not target.is_file() or target.stat().st_size == 0:
            raise RuntimeError("FFmpeg did not produce a valid MP4 output.")
        result["artifacts"] = [str(target)]
    elif operation == "inspect_media":
        result["report"] = _run(["mediainfo", "--Output=JSON", str(source)], timeout=60)
    elif operation == "detect_scenes":
        threshold = float(options.get("threshold", 27.0))
        if not 1.0 <= threshold <= 100.0:
            raise ValueError("Scene threshold must be between 1 and 100.")
        video = open_video(str(source))
        manager = SceneManager()
        manager.add_detector(ContentDetector(threshold=threshold))
        manager.detect_scenes(video)
        result["scenes"] = [{"start": str(a.get_timecode()), "end": str(b.get_timecode())} for a, b in manager.get_scene_list()]
    elif operation == "transcribe":
        model = Path(str(options.get("model_path", ""))).resolve()
        if not model.is_file() or not str(model).startswith("/models/"):
            raise ValueError("A Whisper model mounted under /models is required.")
        target = output / "transcript"
        _run(["whisper-cli", "-m", str(model), "-f", str(source), "-osrt", "-of", str(target)])
        artifact = target.with_suffix(".srt")
        if not artifact.is_file():
            raise RuntimeError("whisper.cpp did not produce an SRT artifact.")
        result["artifacts"] = [str(artifact)]
    elif operation == "validate_timeline":
        if source.suffix.lower() not in {".otio", ".json"}:
            raise ValueError("Timeline input must be OTIO or JSON.")
        timeline = otio.adapters.read_from_file(str(source))
        result["timeline"] = {"tracks": len(timeline.tracks), "duration": str(timeline.duration()), "clips": sum(1 for _ in timeline.find_clips())}
    elif operation == "render_blender":
        if source.suffix.lower() != ".blend":
            raise ValueError("Blender render requires a .blend project.")
        frame = int(options.get("frame", 1))
        if frame < 1 or frame > 100000:
            raise ValueError("Frame index is outside the allowed range.")
        target = output / "blender_frame"
        _run(["blender", "-b", str(source), "-o", str(target), "-F", "PNG", "-f", str(frame)], timeout=3600)
        artifact = Path(str(target) + f"{frame:04d}.png")
        if not artifact.is_file():
            raise RuntimeError("Blender did not produce the expected frame.")
        result["artifacts"] = [str(artifact)]
    return result
