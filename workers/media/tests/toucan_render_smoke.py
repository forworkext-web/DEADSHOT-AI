import os
import tempfile
from pathlib import Path

os.environ.setdefault("DEADSHOT_WORK_ROOT", tempfile.mkdtemp(prefix="deadshot-toucan-smoke-"))
os.environ.setdefault("CELERY_BROKER_URL", "memory://")
os.environ.setdefault("CELERY_RESULT_BACKEND", "cache+memory://")

from PIL import Image
import opentimelineio as otio
from app.tasks import _job_dir, _render_otio

job = _job_dir("toucan-full-otio-smoke")
frames = job / "frames"
frames.mkdir(parents=True, exist_ok=True)
for index in range(8):
    Image.new("RGBA", (320, 180), (index * 24, 80, 180, 255)).save(frames / f"frame.{index + 1:04d}.png")

rate = 24
def rt(value):
    return otio.opentime.RationalTime(value, rate)
def tr(start, duration):
    return otio.opentime.TimeRange(rt(start), rt(duration))

sequence = otio.schema.ImageSequenceReference(
    target_url_base=frames.as_uri() + "/",
    name_prefix="frame.",
    name_suffix=".png",
    start_frame=1,
    frame_step=1,
    rate=rate,
    frame_zero_padding=4,
    available_range=tr(0, 8),
)
clip_a = otio.schema.Clip(
    name="sequence-transition-in",
    media_reference=sequence,
    source_range=tr(0, 8),
)
clip_a.effects.append(otio.schema.Effect(effect_name="toucan:Invert"))
generator = otio.schema.GeneratorReference(
    generator_kind="toucan:Fill",
    parameters={"size": [320, 180], "color": [0.0, 0.0, 1.0, 1.0]},
    available_range=tr(0, 8),
)
clip_b = otio.schema.Clip(name="generator-transition-out", media_reference=generator, source_range=tr(0, 8))
transition = otio.schema.Transition(
    name="cross-dissolve",
    transition_type="toucan:Dissolve",
    in_offset=rt(3),
    out_offset=rt(3),
)
bottom = otio.schema.Track(name="V1", kind=otio.schema.TrackKind.Video)
bottom.extend([clip_a, transition, clip_b])
top = otio.schema.Track(name="V2", kind=otio.schema.TrackKind.Video)
top_clip = otio.schema.Clip(name="overlay-generator", media_reference=generator, source_range=tr(0, 10))
top_clip.effects.append(otio.schema.Effect(effect_name="toucan:Flip"))
top.append(top_clip)
timeline = otio.schema.Timeline(name="DEADSHOT Toucan multi-track transition smoke")
timeline.tracks.append(bottom)
timeline.tracks.append(top)
timeline_path = job / "full.otio"
otio.adapters.write_to_file(timeline, str(timeline_path))
output = job / "output" / "full-otio.mp4"
output.parent.mkdir(parents=True, exist_ok=True)
report = _render_otio(job, timeline_path, output, {"width": 320, "height": 180})
assert output.is_file() and output.stat().st_size > 0
assert report["renderer"] == "Toucan"
assert report["tracks_and_stacks"] >= 3, report
assert report["transitions"] >= 1, report
assert report["effects"] >= 2, report
assert report["width"] <= 320 and report["height"] <= 180, report
print("Toucan OTIO end-to-end smoke passed:", report)
