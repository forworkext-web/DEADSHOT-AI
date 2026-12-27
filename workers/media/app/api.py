import json
import shutil
import subprocess
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import JSONResponse
from .security import verify_headers
from .tasks import ALLOWED, ROOT, run_media_job, celery_app

app = FastAPI(title="DEADSHOT Media Worker", version="1.0.0")
MAX_UPLOAD = 2 * 1024 * 1024 * 1024

@app.middleware("http")
async def authenticate_worker_api(request: Request, call_next):
    # Authenticate before FastAPI parses multipart Form/UploadFile bodies; otherwise
    # an unsigned caller could force disk spooling before the route handler rejects it.
    if request.url.path.startswith("/v1/"):
        verify_headers(request)
    return await call_next(request)

@app.get("/health")
def health():
    return {"status": "ok", "service": "deadshot-media-worker"}

def _worker_capabilities():
    binaries = {
        name: shutil.which(name) is not None
        for name in [
            "ffmpeg", "ffprobe", "blender", "whisper-cli", "tesseract",
            "NatronRenderer", "oiiotool", "mediainfo", "vmaf", "toucan-render"
        ]
    }
    try:
        import ctypes.util
        binaries["rnnoise_library"] = ctypes.util.find_library("rnnoise") is not None
    except Exception:
        binaries["rnnoise_library"] = False
    binaries["whisper_tiny_model"] = Path("/models/ggml-tiny.bin").is_file()
    try:
        languages = subprocess.run(
            ["tesseract", "--list-langs"], capture_output=True, text=True, timeout=10, check=True
        ).stdout.splitlines()
        binaries["tesseract_languages"] = sorted(set(languages) & {"eng", "ben"})
    except Exception:
        binaries["tesseract_languages"] = []

    requirements = {
        "inspect_media": ["mediainfo"],
        "detect_scenes": ["ffmpeg"],
        "transcribe": ["whisper-cli", "whisper_tiny_model"],
        "validate_timeline": [],
        "render_blender": ["blender"],
        "transcode": ["ffmpeg", "ffprobe"],
        "render_timeline": ["toucan-render", "ffmpeg", "ffprobe"],
        "denoise_audio": ["ffmpeg", "rnnoise_library"],
        "natron_render": ["NatronRenderer"],
        "image_inspect": ["oiiotool"],
        "image_convert": ["oiiotool"],
        "vmaf_compare": ["vmaf", "ffmpeg"],
        "ocr_image": ["tesseract"],
        "validate_subtitles": []
    }
    ready = []
    for operation in ALLOWED:
        if not all(bool(binaries.get(requirement)) for requirement in requirements.get(operation, [])):
            continue
        if operation == "ocr_image" and not {"eng", "ben"}.issubset(set(binaries["tesseract_languages"])):
            continue
        ready.append(operation)
    available = sorted(ready)
    return available, binaries


@app.get("/v1/tools")
def tools(request: Request):
    # Capabilities can expose installed software and worker topology; require the same
    # timestamped HMAC authentication as job submission and artifact access.
    verify_headers(request)
    available, binaries = _worker_capabilities()
    return {
        "available": available,
        "binaries": binaries,
        "core": ["ffmpeg", "opentimelineio", "toucan-render", "blender"],
        "notes": {
            "crossref": "public scholarly metadata API; no account required",
            "europe_pmc": "public scholarly metadata API; no account required",
            "openalex": "public scholarly metadata API; no account required",
            "gdelt": "public general-web index; no account required",
            "research_library": "local encrypted project evidence ledger; no external account required"
        }
    }

@app.post("/v1/jobs")
async def create_job(request: Request, operation: str = Form(...), options_json: str = Form("{}"), file: UploadFile = File(...)):
    verify_headers(request)
    if operation not in ALLOWED:
        raise HTTPException(status_code=400, detail="Operation is not allowlisted.")
    available, _ = _worker_capabilities()
    if operation not in available:
        raise HTTPException(status_code=503, detail="Required worker tool is not installed or ready for this operation.")
    name = Path(file.filename or "upload.bin").name
    if name in {"", ".", ".."} or len(name) > 120:
        raise HTTPException(status_code=400, detail="Invalid upload filename.")
    job_id = uuid.uuid4().hex
    directory = (ROOT / job_id).resolve()
    directory.mkdir(parents=True, exist_ok=False)
    destination = directory / name
    total = 0
    try:
        with destination.open("wb") as out:
            while chunk := await file.read(1024 * 1024):
                total += len(chunk)
                if total > MAX_UPLOAD:
                    raise HTTPException(status_code=413, detail="Upload exceeds the 2 GiB worker limit.")
                out.write(chunk)
        options = json.loads(options_json)
        if not isinstance(options, dict):
            raise ValueError("Options must be a JSON object.")
        task = run_media_job.delay(job_id, operation, name, options)
        return {"job_id": job_id, "task_id": task.id, "status": "queued"}
    except Exception:
        shutil.rmtree(directory, ignore_errors=True)
        raise

@app.get("/v1/jobs/{task_id}")
async def job_status(task_id: str, request: Request):
    verify_headers(request)
    if not task_id or len(task_id) > 80:
        raise HTTPException(status_code=400, detail="Invalid task ID.")
    task = celery_app.AsyncResult(task_id)
    payload = {"task_id": task_id, "state": task.state}
    if task.successful():
        payload["result"] = task.result
    elif task.failed():
        payload["error"] = "Task failed; inspect worker logs using the job ID."
    return JSONResponse(payload)

@app.get("/v1/jobs/{task_id}/artifacts/{artifact_name}")
async def download_artifact(task_id: str, artifact_name: str, request: Request):
    verify_headers(request)
    if not artifact_name or Path(artifact_name).name != artifact_name:
        raise HTTPException(status_code=400, detail="Invalid artifact name.")
    task = celery_app.AsyncResult(task_id)
    if not task.successful():
        raise HTTPException(status_code=409, detail="Job has not completed successfully.")
    result = task.result if isinstance(task.result, dict) else {}
    candidates = result.get("artifacts", [])
    matches = [Path(item).resolve() for item in candidates if Path(item).name == artifact_name]
    if len(matches) != 1:
        raise HTTPException(status_code=404, detail="Artifact not found.")
    artifact = matches[0]
    if ROOT.resolve() not in artifact.parents or not artifact.is_file():
        raise HTTPException(status_code=404, detail="Artifact is unavailable.")
    from fastapi.responses import FileResponse
    return FileResponse(artifact, filename=artifact.name, media_type="application/octet-stream")
