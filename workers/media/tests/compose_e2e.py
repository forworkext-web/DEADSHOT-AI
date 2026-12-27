import hashlib
import hmac
import json
import os
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

BASE = os.environ.get("DEADSHOT_WORKER_E2E_URL", "http://127.0.0.1:8080")
SECRET = os.environ["DEADSHOT_WORKER_SECRET"].encode()
if len(SECRET) < 32:
    raise SystemExit("E2E secret must be at least 32 bytes")


def call(method, path, body=None, content_type=None, signed=True):
    payload = body or b""
    headers = {}
    if content_type:
        headers["Content-Type"] = content_type
    if signed:
        timestamp = str(int(time.time()))
        message = f"{timestamp}.{method}.{path}.{len(payload)}".encode()
        headers["X-Deadshot-Timestamp"] = timestamp
        headers["X-Deadshot-Signature"] = hmac.new(SECRET, message, hashlib.sha256).hexdigest()
    request = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.status, response.read()


# Public liveness only; capabilities must reject unsigned requests.
for attempt in range(60):
    try:
        status, _ = call("GET", "/health", signed=False)
        if status == 200:
            break
    except Exception:
        if attempt == 59:
            raise
        time.sleep(2)

try:
    call("GET", "/v1/tools", signed=False)
    raise AssertionError("Unsigned /v1/tools request unexpectedly succeeded")
except urllib.error.HTTPError as error:
    assert error.code == 401, error.code

status, payload = call("GET", "/v1/tools")
assert status == 200
tools = json.loads(payload)
required_tools = {
    "inspect_media", "detect_scenes", "transcribe", "validate_timeline",
    "render_blender", "transcode", "render_timeline", "denoise_audio",
    "natron_render", "image_inspect", "image_convert", "vmaf_compare",
    "ocr_image", "validate_subtitles"
}
missing_tools = required_tools - set(tools["available"])
assert not missing_tools, "Worker image missing required capabilities: " + ", ".join(sorted(missing_tools))

with tempfile.TemporaryDirectory(prefix="deadshot-worker-e2e-") as temp:
    root = Path(temp)
    source = root / "source.mp4"
    subprocess.run([
        "ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i",
        "testsrc=size=320x180:rate=24", "-f", "lavfi", "-i",
        "sine=frequency=440:sample_rate=48000", "-t", "1",
        "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", str(source)
    ], check=True)
    boundary = "DeadshotE2E" + uuid.uuid4().hex
    parts = [
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"operation\"\r\n\r\ntranscode\r\n".encode(),
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"options_json\"\r\n\r\n{{}}\r\n".encode(),
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"source.mp4\"\r\nContent-Type: application/octet-stream\r\n\r\n".encode(),
        source.read_bytes(),
        f"\r\n--{boundary}--\r\n".encode(),
    ]
    body = b"".join(parts)
    status, payload = call("POST", "/v1/jobs", body, f"multipart/form-data; boundary={boundary}")
    assert status == 200
    job = json.loads(payload)
    task_id = job["task_id"]
    result = None
    for _ in range(120):
        status, payload = call("GET", f"/v1/jobs/{task_id}")
        state = json.loads(payload)
        if state["state"] == "SUCCESS":
            result = state["result"]
            break
        if state["state"] in {"FAILURE", "REVOKED"}:
            raise AssertionError("Worker job failed: " + json.dumps(state))
        time.sleep(2)
    assert result is not None, "Worker job did not finish within 240 seconds"
    artifacts = result.get("artifacts", [])
    assert artifacts, result
    artifact_name = Path(artifacts[0]).name
    status, output = call("GET", f"/v1/jobs/{task_id}/artifacts/{artifact_name}")
    assert status == 200 and output, "Artifact download returned empty content"
    rendered = root / artifact_name
    rendered.write_bytes(output)
    probe = subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "default=noprint_wrappers=1:nokey=1", str(rendered)
    ], text=True).strip()
    assert float(probe) > 0
    print("Worker E2E passed: HMAC tools -> upload -> Redis/Celery transcode -> status -> artifact download -> ffprobe")
