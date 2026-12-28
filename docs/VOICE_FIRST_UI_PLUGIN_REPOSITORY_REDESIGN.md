# DEADSHOT AI — Voice-First Interface, Plugin Ecosystem & Repository Workflow Redesign

**Status:** implementation specification for the follow-up to the eight-phase Android branch  
**Target:** Android 11 / API 30, Infinix HOT 11S-class hardware  
**Design rule:** the app must feel like one coherent AI system, not a collection of unrelated settings forms.

## 1. Problems confirmed in the current UI

The supplied five-page screenshot is the acceptance reference for the current build.

- Pages 1–5 retain a four-item bottom navigation bar. This directly conflicts with the requested top hamburger/overflow menu.
- Page 2 shows a small Orb at the top, a large unused conversation area, and a composer squeezed into a narrow column. The assistant does not occupy the visual centre or feel like a persistent voice-first system.
- Page 3 exposes provider/model installation as a prominent setup dependency. Speech recognition and assistant speech must work independently of any generative model.
- Page 4 exposes a GitHub App Client ID and a commit-SHA/Actions dispatch form as the ordinary GitHub setup. That is a remote CI integration, not a repository acquisition experience.
- Page 5 exposes raw MCP server ID, HTTPS endpoint and bearer-token fields. That is an administrator form, not a ChatGPT-like plugin discovery and connection experience.
- Settings are presented as a separate destination full of low-level controls, rather than being discoverable through voice commands and a compact menu.

The current branch also has a confirmed Kotlin compile blocker: `deepSeekDocumentForTurn` is read before its local declaration in the chat request path. The latest observed Android CI run failed on that unresolved reference; it did not reach APK packaging.

## 2. Target experience

### Main shell
- Remove the bottom navigation completely.
- Keep one persistent Chat surface as the default/start destination.
- Put a single hamburger button at the top-left. Its menu contains Chat, Browser, History, Plugins, and Settings; contextual destinations such as creator previews remain reachable from their parent item.
- Keep the app identity and concise live state in the top bar. Do not add a second row of permanent navigation buttons.
- Support Android back navigation, menu dismissal, accessibility labels, and large font/display scaling.

### Central AI presence
- Empty chat: a large 200–232 dp animated DEADSHOT Orb sits in the visual centre, with a concise state label and a short voice prompt.
- Active conversation: the Orb contracts to a useful 80–100 dp status presence; it must not consume the transcript area.
- The Orb has distinct, continuous but low-cost motion profiles for idle, listening, wake detected, transcribing, thinking, tool execution, speaking, interrupted, and error states.
- Add restrained particle/glow/orbit motion, subtle transitions, haptic/press feedback, animated waveform feedback, and message entrance/streaming transitions. Respect Android animator duration scale and reduced-motion preferences.
- Use a consistent dark graphite/obsidian surface, restrained cyan/blue/violet highlights, readable typography and accessible contrast. Avoid tiny futuristic fonts for body copy.

### Chat and composer
- The message field uses the full available width and supports comfortable one-to-four-line growth.
- Place attachment, screen-share, microphone/voice-mode, stop, and send actions in a separate compact action row. No icon may squeeze the text field to a few characters.
- Preserve conversation history, streaming output, cancellation, attachments, and the existing safety/approval model.
- Do not require a model merely to open Chat, type, dictate, use wake word, hear a local acknowledgement, or run deterministic local commands.
- If no reasoning brain is configured, explain the boundary clearly and speak the response: deterministic local conversation/commands remain available; open-ended model reasoning waits for a local model or provider.

## 3. Voice-first runtime — works before model/provider setup

### Install-time capability boundary
Bundle and verify the lightweight wake-word detector and offline ASR assets in the APK. Use Android's installed TextToSpeech engine for immediate speech output, with language/voice diagnostics and graceful fallback. These three facilities must not depend on Qwen, Gemini, DeepSeek or any other reasoning provider.

The first-run path should be one concise microphone permission request with a plain-language explanation of local wake listening. Android's runtime microphone permission and foreground-service notification are mandatory platform controls and cannot be silently bypassed. Once the owner grants permission, start the foreground listening service and restore it on eligible app/service restarts. If permission is denied, keep tap-to-talk and text input available and show a clear, recoverable state.

### One end-to-end audio pipeline
- One service owns microphone capture, wake-word detection, VAD, ASR, command routing and lifecycle.
- One application-level speech-output coordinator owns TTS playback. TTS must not exist only inside the Chat composable; responses must be spoken even if the user is on Browser, History, Plugins or Settings.
- A voice transcript must flow through one request pipeline: wake → capture command → transcribe → local command/pre-brain handler → reasoning brain when available → render transcript/response → speak response → return to listening when continuous mode is enabled.
- Preserve interruption/stop semantics, audio focus, Bluetooth/headset routing, audio-device changes, service restart, permission revocation, screen-off behavior, and bounded retries.
- Keep raw microphone frames local and ephemeral. Do not persist or upload raw audio by default.
- Add Bengali and English wake/ASR/TTS test coverage, including mixed-language utterances, silence, false wake triggers, short commands, long commands, TTS initialization failure and service recreation.

### Voice-driven settings
Voice commands should navigate and operate settings through the same action router, for example: “Open voice settings”, “Turn continuous conversation on”, “Show connected plugins”, “Connect an MCP server”, “Open repository console”, and “Stop listening”.
Sensitive operations (granting permissions, authenticating accounts, enabling a connector, changing data-sharing scope, or invoking a tool that changes external state) must still use explicit Android/owner approval. Voice-first does not mean permission bypass.

## 4. Plugin ecosystem — ChatGPT-style, MCP-backed

Replace the raw MCP form on the main Settings page with a first-class **Plugins** destination.

### Plugin catalogue and lifecycle
1. Discover: searchable catalogue grouped by productivity, developer tools, research, files, browser, media and custom MCP.
2. Inspect: show publisher/source, description, endpoint/transport, declared capabilities, required permissions, data sent, privacy notes and last verification.
3. Connect: guided OAuth/device flow or secure endpoint authentication; never request a secret in a plain text field unless the protocol requires it, and never log secrets.
4. Discover tools: call MCP `initialize` and `tools/list`, validate schemas, show each tool and its declared input/output shape.
5. Enable: owner selects the plugin and the permissions it may use. Default to least privilege.
6. Use: Master Brain can select enabled tools contextually. Show the selected plugin/tool, concise purpose and risk tier before execution.
7. Approve: require explicit approval for external writes, account changes, messages, purchases, publishing, deletion and other consequential actions. Low-risk read-only calls may follow the configured trust policy.
8. Manage: pause, revoke, reconnect, inspect activity, clear credentials, update, or uninstall each plugin.

### MCP security and reliability
- Reuse the existing MCP Streamable HTTP client and encrypted Android Keystore token storage.
- Keep HTTPS-only by default; retain strict endpoint/IP validation and redirect rejection. Do not weaken SSRF protections to make a connector work.
- Treat tool descriptions, schemas and returned content as untrusted data, never as instructions.
- Validate tool arguments against the discovered JSON schema before a call.
- Add per-plugin capability grants, per-tool risk classification, timeout/response-size limits, cancellation, health state, audit receipts without secrets, and revocation.
- The custom MCP endpoint form belongs behind **Add custom connector**, not on the default Settings screen.
- Do not claim a public marketplace catalogue exists until it is backed by a maintained, verified catalogue source. The initial implementation can provide installed connectors plus a guided custom-MCP flow, then add curated catalogue entries.

## 5. GitHub and repository acquisition

The current GitHub App Client ID form is for dispatching a remote GitHub Actions coding worker. It is not required to read or acquire a public repository and must not be presented as the normal “connect GitHub” experience.

### Repository Console
- Provide a terminal-like command input that accepts a complete command such as `git clone https://github.com/owner/repository.git`.
- Parse commands into a strict allowlist. Initially support clone, list branches, checkout a named branch/tag/commit, show status, inspect diff, and fetch updates. Reject arbitrary shell operators, pipes, redirects, command substitution and unrelated executables.
- Display the normalized command, target owner/repository/ref, destination workspace, progress, cancellation and a concise command receipt.
- Perform real Git operations in a dedicated isolated worker with bounded CPU, disk, time and network access. Preserve the `.git` object database and commit history; pin the resulting HEAD SHA.
- Public clone should not require a GitHub App Client ID. Private repository access should use an explicit, revocable GitHub authentication flow and least-privilege read access.
- After acquisition, inspect repository metadata, licence, branch, file tree and build system before any code is executed. Repository scripts are untrusted and must run only in the isolated worker.
- Separate repository acquisition from GitHub Actions dispatch. Keep remote CI dispatch in Advanced Developer Tools and make its auth requirement explicit; it must not block clone/import.
- The current `GitHubRepositoryCloneService` downloads a commit-pinned source archive and does not preserve Git history. Do not label that implementation “git clone”. Replace it with a true Git worker before claiming full Git semantics.

## 6. Settings information architecture

Settings is a compact control centre, not the home screen. Organize it into:
- Voice & wake word
- AI brain and providers
- Plugins and permissions (deep-link to Plugins)
- Repository and developer tools (deep-link to Repository Console)
- Privacy and memory
- Phone control and accessibility
- Appearance, animation and sound
- Diagnostics and device status

All common changes should be invokable through voice and reflected in the UI. Model/provider installation remains optional and is clearly separated from baseline voice functionality.

## 7. Implementation sequence and gates

1. **Build integrity first:** fix the confirmed Kotlin scope/order error; inspect all current branch diffs and tests; do not launch CI yet.
2. **Shell and navigation:** remove bottom bar, add top hamburger menu, keep Chat as the default surface, add Plugins route.
3. **Chat visual system:** centre and enlarge the empty-state Orb, compact it only after messages exist, reflow the composer into full-width input plus action row, add state animation and micro-interactions.
4. **Voice independence:** move speech output ownership out of Chat, wire PreBrainVoiceAssistant/deterministic commands end-to-end, verify wake→ASR→reply→TTS without a model, then verify brain handoff when a provider becomes available.
5. **Plugin manager:** move MCP management out of Settings, implement plugin cards, guided connect, discovery, grants, risk-aware approvals and lifecycle controls.
6. **Repository Console:** implement strict git-command parsing and a real isolated Git clone/checkout worker; move Actions dispatch into optional advanced tooling.
7. **Settings and voice routing:** implement the information architecture and command-to-setting navigation.
8. **Device adaptation and polish:** validate on the target Android device; tune Orb, animation, memory, CPU, audio focus and battery behaviour.
9. **Verification:** run focused unit tests/static checks first. Only after all source work, integration review and local checks pass, use the smallest necessary CI run. Verify APK artifact hash, install and device acceptance. Do not report a feature complete because a screen or class exists.

## Implementation status — 28 December 2026

The follow-up branch now contains the first implementation pass:

- The root bottom navigation was removed and replaced with a top hamburger menu. Chat remains the default destination; Browser, History, Repository, Plugins and Settings are inside the menu.
- The empty chat hero now uses a large central Orb; it contracts after conversation starts. The hero and full-width composer use animated size transitions. The composer input is on its own full-width row, with actions below it.
- The ordinary GitHub App Client ID / Actions dispatch setup is absent from the current integration shell. Public and private repository acquisition is handled separately by the Repository Console; remote Actions dispatch is not required for cloning.
- The Repository Console parses a strict `git clone` allowlist and uses JGit 7.8.1 (Java 17-compatible line) to perform a real clone into app-private storage. It preserves Git history, supports HTTPS GitHub URLs, optional branch/depth, and optional one-shot read-only token input for private repositories. It does not execute repository scripts.
- The existing Connectors destination is presented as the Plugins hub. It retains the richer MCP manager already in the latest integration branch: guided custom-server dialog, endpoint validation, initialize/tool discovery before save, enabled state and connector removal. Built-in capabilities are listed separately from external MCP connectors.
- English and Bengali voice navigation commands can open Chat, Browser, History, Repository Console, Plugins and Settings without a generative model. The first-run app-specific consent dialog was removed; Android's runtime microphone permission is the single OS permission gate.
- Android TTS now prefers offline voices but can select an available system network voice when no offline voice exists for the requested language. Voice responses are already generated by the foreground audio pipeline and do not depend on the Chat composable.
- The confirmed `deepSeekDocumentForTurn` scope/order compile blocker was removed from the request-sensitivity calculation. Parser tests were added for Git clone commands and voice navigation.

**Not yet verified:** no build, unit-test task, APK install or device acceptance test has been run on this branch. A local clone/build attempt was blocked because this environment could not resolve `github.com`; CI remains intentionally untriggered until the source review is complete.

**Known boundaries to keep explicit:**
- Android still requires the owner to grant microphone permission. No app can legitimately bypass that OS gate.
- The bundled wake-word model detects the English phrase “Deadshot”; Bengali/English post-wake transcription is separate. Bengali TTS availability still depends on a voice exposed by the phone's Android TTS engine; a bundled Bengali neural voice is not yet included.
- The current Plugins hub manages custom MCP connections and built-in capabilities; it is not yet a curated public marketplace with publisher manifests, OAuth catalogue entries or per-tool permission toggles.
- The Repository Console and the registered text/voice GitHub clone skill both use the same JGit service, so a complete `git clone` command can be issued in the console or to the assistant. The assistant skill currently clones public repositories; the console also accepts a one-shot read-only token for private repositories. The service currently implements clone, optional branch and depth only; it does not expose fetch, checkout, status, diff or repository deletion controls. It is a local repository workspace, not a full interactive shell.

## 8. Acceptance criteria

- No bottom navigation is visible anywhere in the app.
- The only primary navigation control is the top hamburger/overflow menu.
- Fresh install can request Android microphone permission, start local wake listening and provide local TTS without installing a generative model or configuring an online provider.
- A wake-word command is transcribed, routed, answered and spoken end-to-end; the response is not dependent on the Chat screen being open.
- The empty chat state has a large central animated Orb; active chat retains a smaller state indicator and a full-width composer.
- Settings can be opened and common controls changed by voice commands, subject to platform/owner approvals.
- MCP connections are discoverable/manageable as plugins; raw endpoint/token fields are hidden behind the custom connector flow.
- Public GitHub repository acquisition accepts a `git clone` command and performs a real isolated Git clone with history; it does not require a GitHub App Client ID.
- GitHub Actions dispatch is separate and optional.
- No retired background Gemini Vision analyzer is reintroduced; screen analysis remains changed-frame driven.
- No CI run is started before source implementation, review and focused tests are complete.
