import ctypes
import ctypes.util
import json
import os
import shutil
import subprocess
import zipfile
from pathlib import Path
from urllib.parse import unquote, urlparse

from celery import Celery
import opentimelineio as otio
from scenedetect import open_video, SceneManager
from scenedetect.detectors import ContentDetector
import pysubs2

ROOT = Path(os.environ.get("DEADSHOT_WORK_ROOT", "/work/jobs")).resolve()
ROOT.mkdir(parents=True, exist_ok=True)
celery_app = Celery("deadshot_media", broker=os.environ.get("CELERY_BROKER_URL", "redis://localhost:6379/0"), backend=os.environ.get("CELERY_RESULT_BACKEND", "redis://localhost:6379/1"))
celery_app.conf.update(task_serializer="json", result_serializer="json", accept_content=["json"], task_track_started=True, task_time_limit=7200, worker_prefetch_multiplier=1)
ALLOWED = {"inspect_media", "detect_scenes", "transcribe", "validate_timeline", "render_blender", "transcode", "render_timeline", "denoise_audio", "natron_render", "image_inspect", "image_convert", "vmaf_compare", "ocr_image", "validate_subtitles"}
MAX_INPUT_BYTES = 2 * 1024 * 1024 * 1024
MAX_TIMELINE_CLIPS = 500

def _job_dir(job_id: str) -> Path:
    if not job_id or not all(c in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for c in job_id):
        raise ValueError("Invalid job ID.")
    path = (ROOT / job_id).resolve()
    if ROOT not in path.parents:
        raise ValueError("Invalid job path.")
    path.mkdir(parents=True, exist_ok=True)
    return path

def _run(args: list[str], timeout: int = 3600) -> str:
    try:
        completed = subprocess.run(args, check=True, capture_output=True, text=True, timeout=timeout, shell=False)
        return (completed.stdout + "\n" + completed.stderr)[-12000:]
    except subprocess.CalledProcessError as error:
        details = (error.stdout or "") + "\n" + (error.stderr or "")
        raise RuntimeError(f"Media tool exited with code {error.returncode}: {details[-8000:]}") from error

def _pad_pcm_frame(chunk: bytes, frame_bytes: int) -> bytes:
    if frame_bytes <= 0 or len(chunk) > frame_bytes:
        raise ValueError("Invalid PCM frame size.")
    return chunk.ljust(frame_bytes, b"\x00")


def _trim_pcm_frame(processed: bytes, original_size: int) -> bytes:
    if original_size < 0 or original_size > len(processed):
        raise ValueError("Invalid original PCM frame length.")
    return processed[:original_size]


def _tool(name: str) -> str:
    found = shutil.which(name)
    if not found:
        raise RuntimeError(f"Optional worker tool '{name}' is not installed in this image.")
    return found

def _safe_job_file(job: Path, raw: str) -> Path:
    parsed = urlparse(raw)
    if parsed.scheme not in ("", "file"):
        raise ValueError("Only local media references are allowed in worker timelines.")
    candidate = Path(unquote(parsed.path if parsed.scheme == "file" else raw))
    if not candidate.is_absolute():
        candidate = job / candidate
    resolved = candidate.resolve()
    if job.resolve() not in resolved.parents or not resolved.is_file():
        raise ValueError("Timeline media reference is missing or escapes the job directory.")
    if resolved.stat().st_size > MAX_INPUT_BYTES:
        raise ValueError("Timeline media asset exceeds the 2 GiB per-asset limit.")
    return resolved

def _probe_has_audio(path: Path) -> bool:
    raw = _run(["ffprobe", "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=index", "-of", "csv=p=0", str(path)], 60)
    return bool(raw.strip())

def _render_otio(job: Path, source: Path, target: Path, options: dict) -> dict:
    """Render the complete supported OTIO image/audio graph through Toucan, then encode a 2K MP4."""
    timeline = otio.adapters.read_from_file(str(source))
    if not timeline.tracks:
        raise ValueError("OTIO timeline has no tracks.")

    clip_count = 0
    track_count = 0
    transition_count = 0
    effect_count = 0

    def inspect_container(container):
        nonlocal clip_count, track_count, transition_count, effect_count
        if isinstance(container, (otio.schema.Track, otio.schema.Stack)):
            track_count += 1
            if track_count > 64:
                raise ValueError("OTIO timeline exceeds the 64 nested track/stack limit.")
            effect_count += len(getattr(container, "effects", []))
            for child in container:
                if isinstance(child, otio.schema.Transition):
                    transition_count += 1
                    continue
                if isinstance(child, otio.schema.Clip):
                    clip_count += 1
                    if clip_count > MAX_TIMELINE_CLIPS:
                        raise ValueError("OTIO timeline exceeds the 500 clip limit.")
                    effect_count += len(getattr(child, "effects", []))
                    reference = child.media_reference
                    if isinstance(reference, otio.schema.ExternalReference):
                        target_url = getattr(reference, "target_url", "")
                        if not target_url:
                            raise ValueError(f"OTIO clip '{child.name}' has no media URL.")
                        _safe_job_file(source.parent, target_url)
                    elif isinstance(reference, otio.schema.ImageSequenceReference):
                        first_frame, last_frame = reference.frame_range_for_time_range(child.source_range)
                        frame_step = int(reference.frame_step)
                        if frame_step <= 0:
                            raise ValueError("OTIO image sequence frame_step must be positive.")
                        frame_count = ((last_frame - first_frame) // frame_step) + 1
                        if frame_count <= 0 or frame_count > 200_000:
                            raise ValueError("OTIO image sequence must contain 1-200,000 frames.")
                        missing_policy = str(reference.missing_frame_policy).lower()
                        missing_frames_are_errors = missing_policy.endswith("error") or missing_policy == "0"
                        for frame_number in range(first_frame, last_frame + 1, frame_step):
                            image_number = (frame_number - int(reference.start_frame)) // frame_step
                            frame_url = reference.target_url_for_image_number(image_number)
                            parsed = urlparse(frame_url)
                            if parsed.scheme not in ("", "file"):
                                raise ValueError("OTIO image sequences must use local file references.")
                            raw_path = unquote(parsed.path if parsed.scheme == "file" else frame_url)
                            candidate = Path(raw_path)
                            if not candidate.is_absolute():
                                candidate = source.parent / candidate
                            resolved = candidate.resolve()
                            if source.parent.resolve() not in resolved.parents:
                                raise ValueError("OTIO image sequence path escapes the uploaded project package.")
                            if resolved.exists():
                                if not resolved.is_file() or resolved.stat().st_size > MAX_INPUT_BYTES:
                                    raise ValueError("OTIO image sequence frame is invalid or too large.")
                            elif missing_frames_are_errors:
                                raise ValueError(f"Required OTIO image sequence frame is missing: {candidate.name}")
                    elif isinstance(reference, otio.schema.GeneratorReference):
                        # Toucan's built-in OpenFX generators are rendered natively.
                        pass
                    else:
                        raise ValueError(
                            f"OTIO media reference type '{type(reference).__name__}' is not supported "
                            "by the pinned Toucan worker build."
                        )
                elif isinstance(child, (otio.schema.Track, otio.schema.Stack)):
                    inspect_container(child)
                elif isinstance(child, (otio.schema.Gap, otio.schema.Transition)):
                    pass
                else:
                    raise ValueError(f"Unsupported OTIO composable type: {type(child).__name__}.")

    inspect_container(timeline.tracks)
    if clip_count == 0:
        raise ValueError("OTIO timeline contains no renderable clips or generators.")
    duration_seconds = otio.opentime.to_seconds(timeline.duration())
    if duration_seconds <= 0 or duration_seconds > 4 * 60 * 60:
        raise ValueError("OTIO timeline duration must be positive and not exceed four hours.")

    max_width = int(options.get("width", 2560))
    max_height = int(options.get("height", 1440))
    requested_fps = options.get("fps")
    if max_width < 320 or max_width > 2560 or max_height < 180 or max_height > 1440:
        raise ValueError("Final render profile must remain within the 320p-2K ceiling.")
    if max_width % 2 or max_height % 2:
        raise ValueError("Final render dimensions must be even.")
    if requested_fps is not None and not 1 <= float(requested_fps) <= 60:
        raise ValueError("Requested output frame rate must be between 1 and 60 fps.")

    renderer = _tool("toucan-render")
    size_report = _run([renderer, str(source), "-", "-print_size"], timeout=120)
    import re
    size_match = re.search(r"(?m)^\s*(\d{1,5})x(\d{1,5})\s*$", size_report)
    if not size_match:
        raise RuntimeError("Toucan could not determine the OTIO timeline render dimensions: " + size_report[-1000:])
    source_width, source_height = int(size_match.group(1)), int(size_match.group(2))
    if source_width < 16 or source_height < 16 or source_width > 16384 or source_height > 16384:
        raise ValueError("OTIO source canvas dimensions are outside safe render limits.")

    intermediate = target.with_name(target.stem + ".toucan.mov")
    _run([
        renderer, str(source), str(intermediate),
        "-vcodec", "mjpeg",
        "-acodec", "pcm_s16le",
        "-arate", "48000",
        "-achannels", "2"
    ], timeout=7200)
    if not intermediate.is_file() or intermediate.stat().st_size == 0:
        raise RuntimeError("Toucan did not produce an intermediate movie.")

    scale_filter = (
        f"scale=w='if(gte(iw,ih),min({max_width},iw),min({max_height},iw))':"
        f"h='if(gte(iw,ih),min({max_height},ih),min({max_width},ih))':"
        "force_original_aspect_ratio=decrease:force_divisible_by=2"
    )
    command = ["ffmpeg", "-y", "-v", "error", "-i", str(intermediate)]
    if _probe_has_audio(intermediate):
        command += ["-map", "0:v:0", "-map", "0:a:0"]
    else:
        command += [
            "-f", "lavfi", "-i", "anullsrc=channel_layout=stereo:sample_rate=48000",
            "-map", "0:v:0", "-map", "1:a:0", "-shortest"
        ]
    filters = [scale_filter]
    if requested_fps is not None:
        filters.append(f"fps={float(requested_fps):.6f}")
    command += [
        "-vf", ",".join(filters),
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "19",
        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k",
        "-movflags", "+faststart", str(target)
    ]
    _run(command, timeout=7200)
    intermediate.unlink(missing_ok=True)
    if not target.is_file() or target.stat().st_size == 0:
        raise RuntimeError("FFmpeg final H.264/AAC encoder produced no MP4.")
    probe = json.loads(subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries",
        "format=duration:stream=codec_type,codec_name,width,height",
        "-of", "json", str(target)
    ], text=True, timeout=60))
    streams = probe.get("streams", [])
    video = next((item for item in streams if item.get("codec_type") == "video"), None)
    audio = next((item for item in streams if item.get("codec_type") == "audio"), None)
    if not video or video.get("codec_name") != "h264" or not audio or audio.get("codec_name") != "aac":
        target.unlink(missing_ok=True)
        raise RuntimeError("Final MP4 failed independent H.264/AAC stream verification.")
    return {
        "artifact": str(target),
        "renderer": "Toucan",
        "clips": clip_count,
        "tracks_and_stacks": track_count,
        "transitions": transition_count,
        "effects": effect_count,
        "source_width": source_width,
        "source_height": source_height,
        "width": video.get("width"),
        "height": video.get("height"),
        "duration_seconds": float(probe.get("format", {}).get("duration", 0.0)),
        "fps": float(requested_fps) if requested_fps is not None else None
    }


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
    if operation == "render_timeline":
        timeline_source = source
        if source.suffix.lower() == ".zip":
            package = job / "media-package"
            package.mkdir(exist_ok=True)
            with zipfile.ZipFile(source) as archive:
                members = archive.infolist()
                if len(members) > 2000 or sum(item.file_size for item in members) > MAX_INPUT_BYTES:
                    raise ValueError("Timeline media package exceeds archive safety limits.")
                for item in members:
                    destination = (package / item.filename).resolve()
                    if package.resolve() not in destination.parents and destination != package.resolve():
                        raise ValueError("Media package contains a path traversal entry.")
                    if item.is_dir():
                        destination.mkdir(parents=True, exist_ok=True)
                        continue
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    with archive.open(item) as src, destination.open("wb") as dst:
                        shutil.copyfileobj(src, dst, 1024 * 1024)
            timelines = list(package.rglob("*.otio")) + list(package.rglob("*.json"))
            if len(timelines) != 1:
                raise ValueError("Media package must contain exactly one OTIO timeline.")
            timeline_source = timelines[0]
        elif source.suffix.lower() not in {".otio", ".json"}:
            raise ValueError("Timeline input must be OTIO, JSON or a packaged ZIP.")
        target = output / "timeline-master-2k.mp4"
        report = _render_otio(job, timeline_source, target, options)
        result["artifacts"] = [report["artifact"]]
        result["render"] = report
    elif operation == "denoise_audio":
        target = output / "denoised.wav"
        # RNNoise processes 480-sample float frames at 48 kHz. Convert in bounded
        # chunks, not by buffering an entire feature-length soundtrack in RAM.
        import tempfile
        rn_lib = ctypes.util.find_library("rnnoise")
        if not rn_lib:
            raise RuntimeError("RNNoise native library is unavailable.")
        rn = ctypes.CDLL(rn_lib)
        rn.rnnoise_create.restype = ctypes.c_void_p
        rn.rnnoise_create.argtypes = [ctypes.c_void_p]
        rn.rnnoise_destroy.argtypes = [ctypes.c_void_p]
        rn.rnnoise_process_frame.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_float), ctypes.POINTER(ctypes.c_float)]
        rn.rnnoise_process_frame.restype = ctypes.c_float
        states = [rn.rnnoise_create(None), rn.rnnoise_create(None)]
        if not all(states):
            for state in states:
                if state:
                    rn.rnnoise_destroy(state)
            raise RuntimeError("RNNoise channel state allocation failed.")
        with tempfile.TemporaryDirectory(dir=str(output)) as temp:
            raw_in, raw_out = Path(temp) / "in.f32", Path(temp) / "out.f32"
            _run(["ffmpeg", "-y", "-i", str(source), "-ac", "2", "-ar", "48000", "-f", "f32le", str(raw_in)], timeout=3600)
            frame_bytes = 480 * 2 * 4
            try:
                with raw_in.open("rb") as inp, raw_out.open("wb") as out:
                    while chunk := inp.read(frame_bytes):
                        original_size = len(chunk)
                        if original_size < frame_bytes:
                            chunk = _pad_pcm_frame(chunk, frame_bytes)
                        interleaved = (ctypes.c_float * 960).from_buffer_copy(chunk)
                        left_in, right_in = (ctypes.c_float * 480)(), (ctypes.c_float * 480)()
                        for sample_index in range(480):
                            left_in[sample_index] = interleaved[sample_index * 2] * 32768.0
                            right_in[sample_index] = interleaved[sample_index * 2 + 1] * 32768.0
                        left_out, right_out = (ctypes.c_float * 480)(), (ctypes.c_float * 480)()
                        rn.rnnoise_process_frame(states[0], left_out, left_in)
                        rn.rnnoise_process_frame(states[1], right_out, right_in)
                        cleaned = (ctypes.c_float * 960)()
                        for sample_index in range(480):
                            cleaned[sample_index * 2] = left_out[sample_index] / 32768.0
                            cleaned[sample_index * 2 + 1] = right_out[sample_index] / 32768.0
                        out.write(_trim_pcm_frame(bytes(cleaned), original_size))
            finally:
                for state in states:
                    rn.rnnoise_destroy(state)
            _run(["ffmpeg", "-y", "-f", "f32le", "-ar", "48000", "-ac", "2", "-i", str(raw_out), "-c:a", "pcm_s16le", str(target)], timeout=3600)
        result["artifacts"] = [str(target)]
    elif operation == "natron_render":
        if source.suffix.lower() not in {".ntp", ".xml"}:
            raise ValueError("Natron requires a .ntp project file.")
        renderer = _tool("NatronRenderer")
        target = output / "natron_output"
        _run([renderer, "-b", str(source), "-o", str(target)], timeout=7200)
        artifacts = [str(p) for p in output.glob("natron_output*") if p.is_file()]
        if not artifacts:
            raise RuntimeError("NatronRenderer produced no output.")
        result["artifacts"] = artifacts
    elif operation == "image_inspect":
        result["report"] = _run([_tool("oiiotool"), str(source), "--info", "-v"], timeout=300)
    elif operation == "image_convert":
        ext = str(options.get("format", "png")).lower()
        if ext not in {"png", "jpg", "tif", "exr"}:
            raise ValueError("Unsupported OpenImageIO output format.")
        target = output / f"image-output.{ext}"
        _run([_tool("oiiotool"), str(source), "-o", str(target)], timeout=600)
        result["artifacts"] = [str(target)]
    elif operation == "vmaf_compare":
        if source.suffix.lower() == ".zip":
            package = job / "vmaf-package"
            package.mkdir(exist_ok=True)
            with zipfile.ZipFile(source) as archive:
                members = archive.infolist()
                if len(members) > 100 or sum(item.file_size for item in members) > MAX_INPUT_BYTES:
                    raise ValueError("VMAF comparison package exceeds archive safety limits.")
                for item in members:
                    destination = (package / item.filename).resolve()
                    if package.resolve() not in destination.parents and destination != package.resolve():
                        raise ValueError("VMAF package contains a path traversal entry.")
                    if item.is_dir():
                        destination.mkdir(parents=True, exist_ok=True)
                        continue
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    with archive.open(item) as src, destination.open("wb") as dst:
                        shutil.copyfileobj(src, dst, 1024 * 1024)
            reference_matches = [p for p in package.rglob("*") if p.is_file() and p.stem.lower() == "reference"]
            distorted_matches = [p for p in package.rglob("*") if p.is_file() and p.stem.lower() == "distorted"]
            if len(reference_matches) != 1 or len(distorted_matches) != 1:
                raise ValueError("VMAF ZIP must contain exactly one reference.* and one distorted.* video.")
            reference, distorted = reference_matches[0], distorted_matches[0]
        else:
            reference = _safe_job_file(job, str(options.get("reference", "")))
            distorted = source
        probe = json.loads(subprocess.check_output(
            ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height,r_frame_rate", "-of", "json", str(reference)],
            text=True, timeout=60
        ))
        streams = probe.get("streams", [])
        if not streams:
            raise ValueError("Reference file has no video stream.")
        width = int(streams[0]["width"])
        height = int(streams[0]["height"])
        fps = str(streams[0].get("r_frame_rate", "30/1"))
        if width < 16 or height < 16:
            raise ValueError("Reference video dimensions are invalid.")
        if width > 2560 or height > 1440:
            scale = min(2560 / width, 1440 / height)
            width, height = max(16, int(width * scale) // 2 * 2), max(16, int(height * scale) // 2 * 2)
        ref_y4m, dist_y4m = output / "reference.y4m", output / "distorted.y4m"
        for media, y4m in ((reference, ref_y4m), (distorted, dist_y4m)):
            _run(["ffmpeg", "-y", "-v", "error", "-i", str(media), "-vf", f"scale={width}:{height},fps={fps},format=yuv420p", "-an", "-pix_fmt", "yuv420p", "-f", "yuv4mpegpipe", str(y4m)], timeout=7200)
        target = output / "vmaf.json"
        _run([_tool("vmaf"), "--reference", str(ref_y4m), "--distorted", str(dist_y4m), "--output", str(target), "--json", "--model", "version=vmaf_v0.6.1", "--threads", "2"], timeout=7200)
        if not target.is_file() or target.stat().st_size == 0:
            raise RuntimeError("VMAF CLI did not emit its JSON quality report.")
        result["artifacts"] = [str(target)]
        result["comparison"] = {"width": width, "height": height, "fps": fps, "report": str(target)}
    elif operation == "ocr_image":
        lang = str(options.get("language", "eng")).lower()
        if lang not in {"eng", "ben", "eng+ben"}:
            raise ValueError("OCR language must be eng, ben or eng+ben; other language packs are not installed.")
        result["text"] = _run([_tool("tesseract"), str(source), "stdout", "-l", lang], timeout=600)
    elif operation == "validate_subtitles":
        if source.suffix.lower() not in {".srt", ".ass", ".ssa", ".vtt", ".sub"}:
            raise ValueError("Unsupported subtitle file format.")
        # pysubs2 raises FormatAutodetectionError for a zero-byte file
        # before we can produce the intended invalid/empty-cue QA report.
        subs = pysubs2.SSAFile() if source.stat().st_size == 0 else pysubs2.load(str(source), errors="strict")
        if len(subs) > 50_000:
            raise ValueError("Subtitle file exceeds the 50,000 cue safety limit.")
        errors, warnings = [], []
        if len(subs) == 0:
            errors.append("subtitle file contains no readable cues")
        previous_start, previous_end = -1, -1
        media_duration_ms = options.get("media_duration_ms")
        if media_duration_ms is not None:
            media_duration_ms = int(media_duration_ms)
            if media_duration_ms <= 0 or media_duration_ms > 4 * 60 * 60 * 1000:
                raise ValueError("media_duration_ms must be within the four-hour media limit.")
        for index, line in enumerate(subs, start=1):
            cue_text = line.text or ""
            if line.start < 0 or line.end <= line.start:
                errors.append(f"cue {index}: invalid or negative time range")
            if line.start < previous_start:
                errors.append(f"cue {index}: cues are not in chronological order")
            elif line.start < previous_end:
                errors.append(f"cue {index}: overlaps preceding cue")
            if media_duration_ms is not None and line.end > media_duration_ms:
                errors.append(f"cue {index}: ends after the supplied media duration")
            if not cue_text.strip():
                errors.append(f"cue {index}: empty subtitle text")
            if len(cue_text) > 1000:
                errors.append(f"cue {index}: text exceeds 1000 characters")
            if any(ord(char) < 32 and char not in "\r\n\t" for char in cue_text):
                errors.append(f"cue {index}: contains unsupported control characters")
            if "\ufffd" in cue_text:
                warnings.append(f"cue {index}: contains Unicode replacement characters; check source encoding")
            previous_start = line.start
            previous_end = max(previous_end, line.end)
        report = {
            "valid": not errors,
            "format": source.suffix.lower().lstrip("."),
            "cue_count": len(subs),
            "media_duration_ms": media_duration_ms,
            "errors": errors[:500],
            "warnings": warnings[:500]
        }
        report_path = output / "subtitle-validation.json"
        report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        result["validation"] = report
        result["artifacts"] = [str(report_path)]
    elif operation == "transcode":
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
        model = Path(str(options.get("model_path", "/models/ggml-tiny.bin"))).resolve()
        if not model.is_file() or not str(model).startswith("/models/"):
            raise ValueError("The bundled Whisper Tiny model or a custom model under /models is required.")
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
        counts = {"tracks": 0, "video_tracks": 0, "audio_tracks": 0, "clips": 0, "transitions": 0, "effects": 0, "image_sequences": 0, "generators": 0}
        def count_items(container):
            if isinstance(container, (otio.schema.Track, otio.schema.Stack)):
                if isinstance(container, otio.schema.Track):
                    counts["tracks"] += 1
                    if container.kind == otio.schema.TrackKind.Video:
                        counts["video_tracks"] += 1
                    elif container.kind == otio.schema.TrackKind.Audio:
                        counts["audio_tracks"] += 1
                counts["effects"] += len(getattr(container, "effects", []))
                for child in container:
                    if isinstance(child, otio.schema.Clip):
                        counts["clips"] += 1
                        counts["effects"] += len(getattr(child, "effects", []))
                        reference = child.media_reference
                        if isinstance(reference, otio.schema.ImageSequenceReference):
                            counts["image_sequences"] += 1
                        elif isinstance(reference, otio.schema.GeneratorReference):
                            counts["generators"] += 1
                    elif isinstance(child, otio.schema.Transition):
                        counts["transitions"] += 1
                    elif isinstance(child, (otio.schema.Track, otio.schema.Stack)):
                        count_items(child)
        count_items(timeline.tracks)
        duration = otio.opentime.to_seconds(timeline.duration())
        if duration <= 0 or duration > 4 * 60 * 60:
            raise ValueError("Timeline duration must be positive and not exceed four hours.")
        if counts["clips"] > MAX_TIMELINE_CLIPS:
            raise ValueError("Timeline exceeds the 500 clip safety limit.")
        result["timeline"] = {
            **counts,
            "duration": str(timeline.duration()),
            "duration_seconds": duration,
            "renderer": "Toucan"
        }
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
