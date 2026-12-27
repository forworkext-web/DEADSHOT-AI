import os
import subprocess
import tempfile
from pathlib import Path

test_root = tempfile.mkdtemp(prefix="deadshot-toolchain-smoke-")
os.environ["DEADSHOT_WORK_ROOT"] = test_root
os.environ.setdefault("CELERY_BROKER_URL", "memory://")
os.environ.setdefault("CELERY_RESULT_BACKEND", "cache+memory://")

from PIL import Image, ImageDraw, ImageFont
from app.tasks import _job_dir, run_media_job

job = _job_dir("account-free-toolchain-operations")
image_path = job / "ocr-source.png"
image = Image.new("RGB", (960, 240), "white")
draw = ImageDraw.Draw(image)
font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 88)
draw.text((35, 55), "DEADSHOT OCR TEST", fill="black", font=font)
image.save(image_path)

inspection = run_media_job.run("account-free-toolchain-operations", "image_inspect", image_path.name, {})
assert "960" in inspection.get("report", ""), inspection
converted = run_media_job.run("account-free-toolchain-operations", "image_convert", image_path.name, {"format": "jpg"})
converted_path = Path(converted["artifacts"][0])
assert converted_path.is_file() and converted_path.stat().st_size > 0
ocr = run_media_job.run("account-free-toolchain-operations", "ocr_image", image_path.name, {"language": "eng"})
assert "DEADSHOT" in ocr.get("text", "").upper(), ocr

audio = job / "speech-input.wav"
subprocess.run([
    "ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i",
    "sine=frequency=440:sample_rate=16000:duration=1.5", "-ac", "1", str(audio)
], check=True)
transcription = run_media_job.run("account-free-toolchain-operations", "transcribe", audio.name, {})
assert Path(transcription["artifacts"][0]).is_file(), transcription

blend = job / "simple-scene.blend"
blender_script = f"""
import bpy, math
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.mesh.primitive_cube_add()
bpy.ops.object.camera_add(location=(4, -4, 3))
camera = bpy.context.object
camera.rotation_euler = (math.radians(63), 0, math.radians(45))
scene = bpy.context.scene
scene.camera = camera
bpy.ops.object.light_add(type='AREA', location=(4, -4, 5))
bpy.context.object.data.energy = 1200
engines = {{item.identifier for item in scene.render.bl_rna.properties["engine"].enum_items}}
for candidate in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE", "CYCLES"):
    if candidate in engines:
        scene.render.engine = candidate
        break
else:
    raise RuntimeError("No supported Blender render engine is installed.")
scene.render.resolution_x = 320
scene.render.resolution_y = 180
scene.render.resolution_percentage = 100
scene.render.image_settings.file_format = 'PNG'
bpy.ops.wm.save_as_mainfile(filepath=r'{blend}')
"""
subprocess.run(["blender", "-b", "--python-expr", blender_script], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
render = run_media_job.run("account-free-toolchain-operations", "render_blender", blend.name, {"frame": 1})
rendered = Path(render["artifacts"][0])
assert rendered.is_file() and rendered.stat().st_size > 0

# Real Natron 2.5 headless render using its pinned Constant/Read/Write project fixture.
fixture_dir = Path("/opt/deadshot/natron-fixtures")
ocio_dirs = [path for path in Path("/opt/natron").rglob("OpenColorIO-Configs") if path.is_dir()]
assert ocio_dirs, "Natron OpenColorIO configuration bundle is missing."
natron_project = job / "OcioRoles-2.5.ntp"
project_text = (fixture_dir / "OcioRoles-2.5.ntp").read_text(encoding="utf-8")
project_text = project_text.replace(
    "/tmp/natron250/natron/Resources/OpenColorIO-Configs", str(ocio_dirs[0])
).replace("/tmp/n25ocio", str(job))
natron_project.write_text(project_text, encoding="utf-8")
(job / "OcioRoles-2.5.pfm").write_bytes((fixture_dir / "OcioRoles-2.5.pfm").read_bytes())
natron = run_media_job.run("account-free-toolchain-operations", "natron_render", natron_project.name, {})
natron_artifacts = [Path(item) for item in natron["artifacts"]]
assert natron_artifacts and all(item.is_file() and item.stat().st_size > 0 for item in natron_artifacts), natron

# Verify RNNoise restores the original sample count after its padded final 480-sample frame.
partial_audio = job / "partial-frame-stereo.wav"
subprocess.run([
    "ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i",
    "sine=frequency=440:sample_rate=48000:duration=0.213", "-ac", "2", str(partial_audio)
], check=True)
denoised = run_media_job.run("account-free-toolchain-operations", "denoise_audio", partial_audio.name, {})
denoised_path = Path(denoised["artifacts"][0])
duration = float(subprocess.check_output([
    "ffprobe", "-v", "error", "-show_entries", "format=duration",
    "-of", "csv=p=0", str(denoised_path)
], text=True).strip())
channels = subprocess.check_output([
    "ffprobe", "-v", "error", "-select_streams", "a:0",
    "-show_entries", "stream=channels", "-of", "csv=p=0", str(denoised_path)
], text=True).strip()
assert channels == "2" and abs(duration - 0.213) < 0.01, (channels, duration)

print("OpenImageIO, Tesseract, Whisper Tiny, Blender, Natron and exact-duration RNNoise operations passed.")
import shutil
shutil.rmtree(test_root, ignore_errors=True)
