# The Cosmic Lens — Autonomous Production & Publishing Specification

**Status:** Approved product configuration and implementation acceptance contract. This document is not proof that every listed capability is already implemented or connected to a live account.

## 1. Persistent channel profile

DEADSHOT AI must load this profile as the default channel context for every research, topic-selection, script, visual, audio, thumbnail, metadata, QA and publishing job. The user must not need to restate it for each project.

- **Channel:** The Cosmic Lens
- **Primary subject areas:** Space, astronomy, astrophysics, cosmology, physics, the universe, planetary science, scientific discoveries, frontier science and closely related educational technology.
- **Channel format:** Original long-form English science/educational documentaries plus Shorts derived from or independently supporting those documentaries.
- **Audience:** Global English-speaking viewers; general audiences and students. Explain complex science accessibly without sacrificing accuracy.
- **Narration:** Natural American English; one consistent primary narrator for the whole video and, by default, across the channel. A second voice is rare and must have a clear editorial reason (e.g. a sourced quotation or dramatic contrast).
- **Storytelling:** Balanced, cinematic, curiosity-led and evidence-based. Open with a strong question, surprising fact or visual hook; maintain narrative progression and meaningful payoffs.
- **Visual identity:** Premium cinematic scientific motion graphics; dark cosmic environments where appropriate; high-quality scientific visualisations, animated data, kinetic typography, meaningful transitions and narration-synchronised scene changes. Never rely on a static image with voice-over as the default.
- **Typography:** Custom, high-quality kinetic typography; do not copy a competitor's exact caption or typography design.
- **Export ceiling:** 2K maximum. Never require 4K.
- **Originality and trust:** Original scripts and edits, claim-level source verification, clear asset provenance, rights checks, accurate titles/thumbnails, appropriate synthetic/altered-content disclosure and YouTube policy compliance.
- **Audience setting:** General audience; do not mark made-for-kids automatically. Ask the owner to confirm the legally relevant audience declaration for each channel/video when needed.
- **Default language:** English.
- **Category preference:** Education / Science where the available YouTube category taxonomy supports it.
- **Channel goal:** Build a credible global educational channel and sustainable monetisation eligibility through original, useful content. Never promise monetisation or earnings.

## 2. Topic intelligence and competitor discovery

Before proposing a topic, the research council must gather current evidence from:
1. Google Trends (regional/global interest, rising queries and trend direction);
2. YouTube search and public YouTube results (query suggestions, recent uploads, view velocity where available, titles, formats and audience signals);
3. Relevant competitor channels and videos across the science, space, astronomy, physics and documentary niche;
4. Available connected channel analytics and third-party research connectors, when the owner authorises them.

For each candidate topic, retain:
- query/topic and date/time of observation;
- source URL/provider and region/language where relevant;
- interest/trend direction and evidence window;
- competing videos/channels, upload age and public performance indicators;
- differentiation opportunity and audience relevance;
- factual feasibility, source quality, rights risk and production cost;
- a transparent score with separate demand, competition, freshness, originality, evidence strength and production-feasibility components.

Do not fabricate CTR, search volume, views-per-hour, retention or competitor analytics. Label unavailable metrics as unavailable. Public competitor performance is a research signal, not proof of a video's actual CTR or retention. The system must not copy scripts, footage, thumbnails, branding or distinctive editing.

## 3. Multi-agent decision council

No single specialist agent may independently lock a topic, script, edit, thumbnail, metadata package or publication decision.

Required roles:
- **Research Lead:** sources, claims, recency and uncertainty.
- **Trend & Competitor Analyst:** demand, search signals, competitor patterns and differentiation.
- **Editorial Strategist:** audience fit, narrative, originality and retention.
- **Script Doctor:** factual clarity, story structure and narration quality.
- **Visual Director:** scene-by-scene visual meaning, animation and typography.
- **Sound Designer:** narration, music, ambience, SFX and mix.
- **Copyright & Policy Auditor:** provenance, licences, attribution, reused-content and policy risks.
- **YouTube Growth Analyst:** title/thumbnail/description/chapters and channel analytics.
- **Independent QA Critic:** adversarial review of factual, visual, audio, technical and packaging defects.
- **Orchestrator / Master Brain:** convenes discussion, resolves evidence-backed disagreements and records the final rationale.

Each agent must submit a structured recommendation, evidence, confidence and objections. At least the Research Lead, Editorial Strategist, Copyright Auditor and QA Critic must review a topic/content package before it can pass its stage gate. The Orchestrator records dissent and cannot suppress a blocking rights or factual objection. The owner retains approval over final export and external publishing actions.

## 4. Production pipeline

1. Discover and score candidate topics.
2. Council discussion and topic recommendation.
3. Deep research; build a claim/source ledger and verify material factual claims.
4. Script, hook, narrative outline and narration timing.
5. Script council review and revision.
6. Storyboard and scene plan: every meaningful narration unit receives a matching visual treatment; use genuine motion graphics, scientific visualisations and cleared footage/assets.
7. Generate/import visuals and thumbnail concepts. Every imported asset requires provenance and rights status.
8. Voice generation with one stable primary narrator.
9. Sound design: narration cleanup, licensed music, ambience and SFX, ducking, balanced stems and final loudness/true-peak checks.
10. Professional edit and timeline assembly.
11. Preview before final render; user can request revisions.
12. Render at or below 2K and run independent media, factual, rights, audio, visual and policy QA.
13. Generate a scored QA report with evidence and blocking issues.
14. Create one long-form documentary and three Shorts as separate editable projects; create an individual metadata and thumbnail package for each.
15. Present the final publishing package for owner approval.

## 5. Thumbnail and image-generation requirements

- Add a provider-neutral image-generation adapter interface, with ImageGen-compatible and other explicitly configured providers.
- Thumbnail generation must create real image artifacts, not only prompts or descriptions.
- Produce three or five distinct long-form thumbnail candidates by default, plus a suitable cover/thumbnail candidate for each Short where the target platform/API accepts it.
- Enforce correct aspect ratio, safe margins, legible short text, strong subject hierarchy, channel identity and factual accuracy.
- Do not use misleading imagery, fake evidence, false before/after claims or unrelated sensational visuals.
- Store prompt/model/provider, output hash, source assets and licence/usage terms with each generated image.
- YouTube Shorts cover selection/custom-thumbnail behaviour can vary by client and API support. Detect actual support; otherwise select a valid frame/cover using the supported YouTube workflow and never claim a custom thumbnail was applied if it was not.

## 6. Copyright, rights and monetisation integrity

Copyright metadata alone does not grant ownership, clear third-party material or guarantee YouTube monetisation. Implement a rights-and-originality ledger, not a misleading “copyright metadata fixes monetisation” switch.

For every asset and audio stem, record:
- original / generated / owner-provided / third-party source classification;
- source URL or creator/provider;
- licence name, licence URL/version and proof or owner attestation;
- attribution text and required placement;
- commercial-use, modification, redistribution and platform-use permissions;
- Content ID / claim status where known;
- project usage and final-video time ranges;
- unresolved restrictions and reviewer decision.

Block final export or upload when required rights are unknown, incompatible or disputed. Preserve evidence and attribution in the project. Do not use a standard YouTube licence declaration to imply that third-party assets are cleared. Do not promise that any metadata or workflow guarantees monetisation; YouTube evaluates channel and content under its current policies, including originality and reused/inauthentic-content rules.

## 7. YouTube publishing workflow

Normal delivery does not require a final ZIP. Keep the validated video and project artefacts in app-managed storage and publish through the connected YouTube account.

For each documentary and Short:
1. Generate title alternatives and score them for relevance, clarity, curiosity, accuracy and audience fit. Do not claim predicted CTR as measured CTR.
2. Generate a complete description, source list, disclosure text, hashtags and tags. Avoid keyword stuffing.
3. Add chapters only from real verified timeline timecodes; never invent timestamps.
4. Validate title/description/tag limits and metadata consistency.
5. Attach the reviewed thumbnail when supported.
6. Show the exact video, thumbnail, title, description, tags, chapters, audience declaration and visibility on a review screen.
7. Bind owner approval to the exact video hash, metadata hash, thumbnail hash, visibility and approval time. Any material edit invalidates approval.
8. Upload resumably, stage as **Private** by default, verify the returned YouTube video ID and saved metadata.
9. If the owner selects **Unlisted**, make it Unlisted only after a separate exact-action approval. For scheduled publication, require the exact UTC date/time and owner approval; persist the schedule and verify it with YouTube.
10. Save upload ID, video ID, URL, status, schedule, metadata snapshot, hashes, errors and retries to Creator History. Prevent duplicate uploads and recover safely after process death.

No Public, Unlisted or scheduled publication may occur without explicit owner approval for that exact package. Private staging is the safe default. The app must not claim success until YouTube confirms the operation.

## 8. Connector / plugin architecture

Build a modular connector registry inside DEADSHOT AI. Each connector declares provider, capabilities, OAuth scopes, connection state, health, rate limits, supported actions, data handling, permission prompts and disconnect/revoke controls.

Initial provider targets:
- **YouTube:** Data API upload, metadata, thumbnails, playlists, visibility/scheduling and authorised analytics.
- **Google Drive:** owner-authorised project backup, source/asset import and export; explicit file/folder scope and conflict-safe sync.
- **Instagram:** official Meta-supported professional-account publishing and insights, subject to account type, app review and API capability.
- **Facebook Pages:** official Page publishing and insights, subject to Page role, permissions and Meta app review.

Use official OAuth and provider APIs. Never request or store account passwords. Keep secrets out of the APK and repository; use platform-supported secure token handling. Clearly label read-only versus write capabilities. Every external write (publish, edit, delete, schedule) requires exact-action owner approval. If a provider capability is unavailable due to policy, app review, account type or scope, show it as unavailable rather than simulating it.

Google Drive is an independent connector; it is not a YouTube upload prerequisite. A ChatGPT plugin connection does not automatically connect DEADSHOT AI.

## 9. Scheduling and automation

Provide a durable schedule queue with:
- exact channel, video, metadata and thumbnail hashes;
- requested timezone plus stored UTC execution time;
- target visibility and approval receipt;
- preflight status, retry policy, idempotency key and last provider response;
- pause, edit, cancel and reschedule controls.

Before a scheduled action, revalidate OAuth, approval freshness, file hash, metadata hash, thumbnail, rights, policy and provider constraints. Any content change returns the job to owner review. Use Android WorkManager for durable on-device scheduling where possible; explain that Android battery optimisation, network availability and device shutdown can delay execution. Do not promise background execution at an exact second on a powered-off or restricted device.

## 10. Final video quality score

Use a 100-point evidence-backed rubric:
- factual accuracy and source integrity: 20;
- narrative, hook and audience clarity: 15;
- visual storytelling, animation and scene relevance: 15;
- editing, pacing and continuity: 10;
- narration and intelligibility: 10;
- sound design, mix and loudness: 10;
- title, thumbnail and packaging accuracy: 10;
- rights, originality and policy compliance: 10.

Report each category score, evidence, confidence and defects. Rights/policy blockers, major factual errors, corrupt media, missing audio/video or failed sync are hard failures regardless of total score. AI self-rating alone is not QA: combine deterministic media checks, source/rights checks and independent critic-agent review. A suggested publish threshold is 85/100 with no hard blockers; the owner can inspect and override non-blocking editorial preferences, but cannot silently waive unresolved rights or factual-integrity blockers.

## 11. Remaining integration and acceptance gates

The following must be implemented and verified in the app, not merely documented:
- persistent channel profile storage and automatic context injection;
- real Google Trends and YouTube search/competitor data adapters with dated evidence;
- multi-agent discussion, structured votes, dissent and decision log;
- full sound design stems, licensed music/ambience/SFX, noise processing and loudness QA;
- complete visual engine, decoded asset provider and structured chart/map rendering;
- actual thumbnail image-generation provider integration and artifact validation;
- interactive YouTube dashboard, upload scheduling and process-death resumable-upload recovery;
- Google Drive connector and official Meta Instagram/Facebook Page connectors;
- durable scheduled-job orchestration and exact-action approval UI;
- evidence-backed scoring dashboard and end-to-end tests;
- target Android 11 device acceptance, including memory, thermal, battery, storage, codecs and background restrictions.

No feature is marked complete until its adapter is registered, its health check passes, it creates or performs a real operation, independent tests pass, and the user-facing UI exposes the actual state and limitations.
