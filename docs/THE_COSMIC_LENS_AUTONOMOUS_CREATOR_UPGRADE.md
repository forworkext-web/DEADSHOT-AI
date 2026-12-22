# THE COSMIC LENS — Autonomous Creator & Publishing Upgrade

## Product decision
The final deliverable is no longer a ZIP. DEADSHOT AI should retain project assets and publish or schedule the approved long-form video and its Shorts directly through connected platform integrations. Local export files remain internal working artifacts and recovery copies.

## Persisted channel profile
The machine-readable channel profile is stored at:
- `app/src/main/assets/creator/channel_profiles/the_cosmic_lens.json`
- `source-overlay/app/src/main/assets/creator/channel_profiles/the_cosmic_lens.json`
- `migration/source-snapshot/source-overlay/app/src/main/assets/creator/channel_profiles/the_cosmic_lens.json`

It preloads The Cosmic Lens identity, English/global audience, general viewers and students, science/space/astronomy/planetary science/cosmology/physics/space exploration/astrobiology themes, cinematic educational hybrid visual identity, one consistent primary narrator, 2K ceiling, documentary + Shorts formats, topic research signals, user-named benchmark channels, and approval-based publishing. Channel ID/URL are intentionally unset until the owner connects and verifies the actual YouTube channel.

## Required end-to-end pipeline
1. **Channel-aware topic discovery** — use the saved profile automatically; discover relevant English-language competitor channels/videos and emerging topics. Score audience fit, Google Trends interest/momentum, YouTube search visibility, public competitor view velocity (views divided by time since upload, clearly labelled as a proxy), saturation, novelty, evidence availability, and production feasibility. Never claim private competitor CTR/impressions; these are not publicly available.
2. **Owner topic choice** — show a ranked shortlist with evidence, competitor references, why-now rationale, confidence and uncertainty. No research/script/render begins until the owner selects a topic.
3. **Research & fact-check** — multi-source research, source quality grading, claim ledger, dates, primary sources, counter-evidence, uncertainty labels, citations and source archive.
4. **Story architecture & script** — story-first narrative with hook, stakes, chapter progression, retention payoffs, accessible explanations, verified claims, source references, narration timing and consistent primary narrator. Human/owner review before storyboard.
5. **Storyboard & visual plan** — every narration beat maps to a visual asset or purposeful motion design; define shot type, duration, movement, text treatment, aspect ratio, safe areas, asset source, licence and prompt.
6. **Visual production engine** — combine original procedural animation, scientific simulations, charts/maps, licensed footage and generated images. Image generation is a provider/plugin interface, not a fake local feature. Keep provider keys in secure settings; disclose cost/quotas and allow free/local providers where practical. Fail closed when no provider or licence is available.
7. **Voiceover** — use one channel-consistent primary narrator; secondary voices only for attributed expert quotes/dialogue. Validate pronunciation, timing, missing chunks and audio/video sync.
8. **Full sound design** — multi-track narration, licensed background music, ambience and SFX; cue selection and ducking against narration; fades, EQ/noise treatment where supported, loudness and true-peak measurement, clipping checks, stem provenance and licence records. Do not call narration-only peak mastering a completed soundtrack.
9. **Professional editing & QC** — inspect every scene/beat, visual relevance, pacing, transitions, caption/kinetic typography, sync, black/frozen frames, audio peaks, resolution, aspect ratio, frame rate, export integrity, rights and factual claims. Produce an explainable quality score with category subscores, blockers and recommended fixes. No single agent can self-approve.
10. **Thumbnails** — long-form: generate 3 or 5 distinct original 16:9 candidates after edit/QA; owner selects one. Each Short: generate a distinct 9:16 end-card/thumbnail and insert exactly one second at the end of the rendered Short; test final duration and frame placement.
11. **Metadata & rights review** — propose title variants with evidence-based rationale, description, verified chapter timestamps, tags, hashtags, source credits, licence credits, language/category, paid-promotion and altered/synthetic-content disclosures when applicable, and audience setting. Avoid keyword stuffing and false claims. Validate title/description/tag limits and ensure chapter timestamps come from final timeline timecodes.
12. **YouTube staging & release** — upload as unlisted for review; verify uploaded video ID, processing status, thumbnail, captions, chapters, metadata, copyright/Content ID and checks available in YouTube Studio. Public release or scheduled publication requires fresh explicit owner approval. For API scheduling, use the documented private + publishAt semantics; if owner wants unlisted review first, transition to private only after review before setting publishAt. Persist resumable upload session/offset, idempotency key, retries and duplicate prevention.
13. **Analytics feedback loop** — after publication, collect permitted channel analytics and use observed channel performance to refine future topic/title/thumbnail decisions. Do not invent CTR or guarantee views/monetization.

## Multi-agent governance
Agents: Research & Fact Check; Audience/Trend & Competitor Intelligence; Story/Script; Storyboard/Visual Director; Image Generation/Asset Rights; Voice Director; Sound Designer; Video Editor/QC; Copyright & Monetization Reviewer; Metadata/Packaging; Publishing/Analytics; Producer/Orchestrator.
Each agent returns structured findings, evidence, confidence, risks and objections. A review round must expose disagreements and request rebuttal. The Producer/Orchestrator synthesizes consensus; no specialist can unilaterally approve a material creative, rights, quality or publishing decision. Owner approval is required for topic selection, final creative approval and public/scheduled release.

## Plugin/connector framework
Use a capability-based connector registry with OAuth scopes, provider manifests, health checks, rate limits, revocation, audit logs, secure token storage and explicit action permissions. Initial connectors:
- YouTube Data API + YouTube Analytics: channel verification, uploads, metadata, thumbnails, playlists, scheduling/visibility, analytics.
- Google Drive: project backup, approved asset import/export and delivery archive.
- Instagram and Facebook: add only through supported official Meta APIs and account eligibility; no scraping or private UI automation. Publish capabilities depend on account type, permissions and platform review.
- Image generation: provider adapters with capability, quota, price/free-tier, image size, commercial-use terms and key handling.
All connectors must show connected account identity and exact granted scopes. Disconnect/revoke must be available.

## Important platform/policy constraints
- YouTube API supports public/private/unlisted visibility; scheduled `status.publishAt` is set only while the video is private and must be future-dated. See official API docs.
- Copyright metadata does not grant rights and cannot guarantee monetization. Maintain actual licences and asset provenance; use YouTube Studio's available copyright checks. Monetization requires original, non-repetitious value and commercial rights to every audio/visual element. AI assistance alone does not guarantee or prevent monetization.
- Google Trends API is still alpha / limited access. Until approved, use transparent fallbacks (Trends website/export and permitted public trend/search signals); label source and freshness. Do not present an unofficial endpoint as Google's official API.
- Public competitor metrics are proxies only; CTR and impressions are private channel analytics.

## Implementation acceptance criteria
- The saved channel profile is loaded by Creator Studio at first open and editable without re-entering it each project.
- Topic discovery outputs a source-backed competitor/trend shortlist; selection is a hard gate.
- Script and storyboard cannot skip evidence/review gates.
- Timeline renderer supports licensed/generated visual assets and 2K max output.
- Sound designer produces real multi-track soundtrack with auditable licences and loudness report.
- Long-form thumbnail candidates and one-second Short end-cards are generated and verified in the final media file.
- Multi-agent review records individual verdicts, disagreements and final consensus.
- YouTube OAuth connects and verifies the owner channel; upload defaults to unlisted staging; public/scheduled release is approval-bound.
- Google Drive/Meta/image providers are capability-gated plugins, not hard-coded promises.
- No final ZIP is required. Projects remain in local history/Drive backup and publish directly when approved.
- CI tests all new parsers, workflow state transitions, retry/idempotency, schedule validation, asset-rights gates and media end-card timing. Real OAuth, image generation and physical Android behaviour require owner/device acceptance testing.
