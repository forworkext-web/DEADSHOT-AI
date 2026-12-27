# DEADSHOT AI — Dual Character Voice and Dark Security Acceptance

## Product invariants
- Normal and Dark are two fixed character identities, not two brains.
- Qwen3-1.7B remains the one shared local Master Brain. Conversation, memory, tools and permission boundaries are shared.
- Character switching is voice-command-only. No mode buttons or character selector are introduced.
- Normal and Dark keep separate prompt/personality profiles and distinct offline Android TTS voice identity slots.

## Character contracts

### Normal
Warm, calm, friendly, patient, approachable and collaborative. Explains patiently, listens first, gives practical steps and communicates uncertainty clearly.

### Dark
Tactical, direct, analytical, skeptical, precise and decisive. Uses evidence-led briefings, challenges assumptions and surfaces attack surfaces, failure modes, operational risks and trade-offs. It retains the full 19-module Dark Security framework and Dark-only capability bridge.

### Language
Both characters are instructed to understand and respond in Bengali, English, natural Bengali-English code-switching, and any other language supported by the Master Brain. The speech router splits mixed-script responses and selects an offline Android TTS voice for each detected script/language. Languages sharing the Latin script follow the device locale unless upstream language metadata is supplied. Actual spoken-language coverage depends on installed offline Android voice data.

## Voice implementation
- Normal selects offline Android TTS voice identity slot 0 for each detected language.
- Dark selects offline Android TTS voice identity slot 1 for that same language.
- Their delivery profiles differ: Normal warm/natural with a slightly brighter pitch; Dark deeper/tactical with a lower pitch. Both use the same target playback speed.
- The selector sorts installed, non-network voices by locale match, quality and latency, then selects a distinct voice ID.
- There is deliberately no fallback from Dark to Normal's speaker. If the device has only one offline voice for a language, playback returns a clear missing-second-voice error.
- Android voice IDs are distinct engine identities, but the actual perceived speaker difference must be listening-tested on the target phone. A different ID alone is not proof of a distinct human-sounding voice.

## Dark security specialization
The 19-module curriculum and offline rule packs live in DarkSecurityModuleEngine. The Dark Capability Bridge exposes:
- SECURITY_MODULE for one named module.
- SECURITY_MODULE_BATCH for bounded all-19 offline triage.
- TERMINAL_DIAGNOSTICS for fixed read-only Android diagnostics.
- CYBER_DEPENDENCY_AUDIT for the existing OSV dependency audit.
- REPOSITORY_AUDIT for public GitHub repository metadata/tree inspection.
- ENGINEERING_STATUS for exact-SHA Coding Engineer status.

The 19 rule packs inspect supplied source/configuration/log/evidence text. They do not connect to targets, exploit, execute samples, run arbitrary shell, mutate files or certify a system as secure. No-match is not proof of security. Active testing or consequential changes require explicit written scope and owner approval. If a requested advanced operation has no registered executor, Dark must label it analysis/planning only and never fabricate execution.

## Verification status
- Source changes and regression tests are committed to the feature branch.
- Exact-head CI/unit tests and APK build have not yet been confirmed.
- The Infinix HOT 11S must be checked for at least two distinct offline Bengali voices and two distinct offline English voices. If a language only has one offline voice, install a second compatible offline voice before claiming both characters have separate voices in that language.
- Listening tests must confirm that the two selected voices sound recognizably different in Bengali and English, and that code-switched output changes language correctly.
- Device testing must also verify voice switching, persistence, playback cancellation, language fallback and Dark security bridge behavior.
- Do not mark this work DEVICE_VERIFIED until those checks pass.