# Documentary Workflow Backend Status

Candidate: integration/deadshot-openultron-superpowers-2026-12-27 · PR #66 (Draft)  
Status: backend workflow foundations produce owner-review outputs; there is no Content Studio screen or separate production destination.

## Working source adapters
- Project-scoped trusted asset library stores provenance metadata and SHA-256 hashes; timeline materialization rechecks identity before use.
- Timeline projects are editable and stored in app-private protected storage.
- Image files are decoded with bounded sampling; video frames use scaled frame retrieval. Preview source frames are capped to a 1920-pixel maximum edge to reduce bitmap memory pressure.
- Procedural Canvas motion and text/graphic treatments can be rendered into H.264/AAC review previews.
- Android platform TTS produces offline narration WAV files. The sound adapter mixes narration into a stereo PCM WAV master with measured peak levels and a hash.
- Thumbnail generation writes actual procedural 1280x720 PNG images and a SHA-256 manifest.
- Media QA reopens the generated file and checks the encoded output; final export remains gated by independent evidence/rights and owner approval.
- Three-Short batch runs one Short at a time and reports actual preview/thumbnail step outcomes rather than counting a plan as a finished video.

## Explicit limits
- The review video renderer is not a generative footage model and does not claim live-action stock footage is automatically created.
- Chart and map treatments remain placeholders until structured source data is provided.
- Original procedural underscore, ambience and transition accents are generated locally without sampled recordings. Every stem is SHA-256/provenance indexed; a separate explicit owner command approves the exact stem hashes, and independent QA blocks final export until that review is recorded. These assets are not substitutes for a human sound designer or licensed cinematic libraries. Imported external stems still require owner rights evidence; LUFS/true-peak mastering and target-device listening acceptance remain incomplete.
- Thumbnail graphics are procedural, not generated photographs. The YouTube analyst can now compare a bounded public topic-search sample (titles, channels, dates and available public engagement counts) alongside the owner's private channel analytics; it cannot access private competitor analytics or claim a complete market census. CTR prediction still requires controlled experiments.
- Three-Short batch creates review assets and metadata; it is not yet orchestrated through the final approved package/export/publishing pipeline.
- Final owner-approved documentary delivery and full asset-rights verification remain incomplete.

## Release acceptance
CI proves the exact checked commit compiles, passes JVM tests and assembles a debug APK. It does not prove HOT 11S playback, audio quality, thermal stability, memory, codec behavior, OAuth, signing or final publishing acceptance. Check the latest exact-head Actions run linked from PR #20.
