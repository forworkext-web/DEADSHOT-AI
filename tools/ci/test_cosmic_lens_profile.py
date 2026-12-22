#!/usr/bin/env python3
"""Contract test for the persistent The Cosmic Lens creator profile."""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROFILE = ROOT / "app/src/main/assets/creator/channel_profiles/the_cosmic_lens.json"


def main() -> None:
    if not PROFILE.is_file():
        raise SystemExit(f"Missing persistent channel profile: {PROFILE}")
    data = json.loads(PROFILE.read_text(encoding="utf-8"))

    assert data["profile_id"] == "the_cosmic_lens"
    channel = data["channel"]
    assert channel["name"] == "The Cosmic Lens"
    assert channel["language"] == "en"
    assert channel["primary_market"] == "global_english_speaking_audience"

    content_scope = data["content_scope"]
    topics = " ".join(content_scope["core_topics"]).lower()
    for required in ("space", "astronomy", "planet", "cosmology", "physics"):
        assert required in topics, f"Missing required channel topic: {required}"
    audience = " ".join(content_scope["audience"]).lower()
    assert "general" in audience and "student" in audience
    assert content_scope["voice"]["primary_narrator"]
    assert "one consistent" in content_scope["voice"]["primary_narrator"].lower()
    assert any("2k" in rule.lower() or "2560x1440" in rule.lower()
               for rule in content_scope["quality_rules"])

    production = data["production_defaults"]
    assert production["research_before_script"] is True
    assert production["storyboard_before_visual_render"] is True
    assert production["preview_before_final_export"] is True
    assert production["owner_approval_before_publication"] is True
    assert production["shorts_count"] == 3
    assert "final one-second" in production["shorts_end_card"].lower()

    publishing = data["publishing_defaults"]
    assert publishing["initial_visibility"] == "unlisted"
    assert "never invent" in publishing["chapters"].lower()

    governance = data["agent_governance"]
    assert "multi-agent" in governance["decision_policy"].lower()
    assert len(governance["required_roles"]) >= 6

    print("The Cosmic Lens profile contract passed: identity, audience, niche, voice, 2K ceiling, three Shorts, unlisted staging and multi-agent governance.")


if __name__ == "__main__":
    main()
