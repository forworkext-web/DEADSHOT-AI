# Account Specialist and Conversational Skill Builder

## YouTube Account Specialist

The root Android runtime registers `youtube_account_specialist` against the connected Google/YouTube OAuth session. Read operations use the Data/Analytics API read gateway and verify the corresponding granted capability. Supported reads are:

- `capabilities`
- `channel_profile`
- `analytics` with ISO dates
- `list_videos`, `list_comments`, and `list_playlists` with bounded pagination

The Specialist also exposes the following typed mutation operations through a separate action gateway:

- Comment: `reply_comment`, `delete_comment`, `hold_comment`, `mark_comment_spam`
- Video: `update_video_metadata`, `change_video_visibility`, `schedule_video`
- Playlist: `create_playlist`, `update_playlist`, `delete_playlist`, `add_video_to_playlist`, `remove_video_from_playlist`

Every mutation requires all of the following:
1. The operation is in the strict allowlist and its JSON fields match the operation schema.
2. The runtime's host-side TaskOrchestrator receives an explicit owner approval.
3. The resulting short-lived receipt is bound to the SHA-256 digest of the exact full task instruction.
4. The account adapter checks the OAuth capability for the operation.
5. The YouTube manager/API layer validates a second approval against the action kind, resource ID and canonical action-payload digest.

A changed instruction or payload, expired receipt, missing OAuth capability, unregistered operation, or absent action adapter fails closed. The model cannot self-approve an action.

Video upload remains on the dedicated verified private-upload path. Public release or scheduled/public visibility changes require their own separate approval after upload/processing. No arbitrary filesystem path or shell command is accepted by the Account Specialist.

## Command-driven workflows

The owner can invoke `/workflow <natural-language request>` in chat or voice dictation. The Master Brain composes a dependency graph from the exact currently registered skill IDs. The host validates every step, dependency, action kind and resource boundary before executing registered adapters.

There is no fixed 64-step ceiling anymore. Workflow JSON is capped at 1 MiB and a serialized checkpoint at 1.5 MiB; step instructions, dependency outputs, per-step result sizes, available Android memory, execution duration, API quotas and adapter-specific limits remain bounded. Execution is sequential and resumable; unsupported engines are blocked, not simulated.

The workflow UI exposes paused sensitive steps as individual approval cards. Approving a card resumes the workflow from verified successful-step results and authorizes only that step. Later sensitive steps request approval separately.

## Conversational Skill Builder

During normal chat or microphone dictation, the owner can ask DEADSHOT to create a reusable skill and refine it across turns. The Master Brain proposes a complete `<DEADSHOT_SKILL_DEFINITION>` block. The host-side parser accepts only this schema:

```json
{
  "id": "weekly_report",
  "name": "Weekly Channel Report",
  "description": "Collect current public channel information and prepare a report.",
  "steps": [
    {
      "id": "collect",
      "skill_id": "youtube_account_specialist",
      "instruction": "{\"operation\":\"channel_profile\"}",
      "depends_on": [],
      "action_kind": "SCROLL_OR_SEARCH"
    }
  ]
}
```

The proposal can reference only skills already registered in the app. Extra fields, executable code, shell commands, arbitrary URLs, unknown skills, invalid dependencies, duplicate IDs and cycles are rejected. The app renders a preflight simulation before the owner can press **SAVE & ADD**.

Approved definitions are encrypted at rest with a dedicated Android Keystore AES-GCM alias, atomically written to app-private storage, and revalidated before being restored at startup. Activating a recipe registers a normal app skill that invokes the existing workflow engine. It does not load or execute generated code.

To keep the approval boundary clear, a saved custom skill cannot hide a sensitive/external mutation inside its recipe. Such actions must be invoked as a direct workflow, where the UI requests a fresh approval for each action.

## Test coverage added

- Account Specialist read path: profile, capabilities, analytics dates, paged videos/comments/playlists, missing OAuth scope, malformed input and cancellation.
- Account Specialist mutation path: each supported write operation has a distinct automated test and verifies the correct typed action approval.
- Task orchestration: specialist-level approval, exact instruction binding and expiry.
- Workflow: preflight surfaces specialist-specific approval; an account write step pauses and runs only after explicit approval.
- Workflow scale: parser accepts 128 steps, executor runs 100 steps, and checkpoint codec restores 100 steps; oversized plans are rejected by the byte-size boundary.
- Skill Builder: iterative draft updates, preflight without execution, explicit activation confirmation, encrypted storage round-trip, restart rehydration, unknown-engine rejection, arbitrary-code rejection and sensitive-action blocking.

## Verification status

Source-level changes and automated tests are committed on `feature/superpower-upgrade-roadmap`. GitHub Actions build/test results and physical Infinix HOT 11S acceptance testing must be checked separately. A green CI build does not prove the live Google OAuth session, actual account permissions or device execution works on the owner's phone.
