# YouTube Account Specialist — Execution Engine Contract

## Scope

Upgrade the registered `youtube_account_specialist` from a read-only reporting adapter into a least-privilege account execution engine. The Android runtime already exposes an OAuth-backed `CreatorYouTubeChannelManager` with read and mutation methods; the current specialist is intentionally wired through `YouTubeAccountReadGateway` and rejects every mutation. Do not claim write execution until the approval and runtime paths below are implemented and tested.

## Required execution capabilities

### Read operations
- OAuth capability inspection and channel profile
- Analytics over validated date ranges
- Paginated videos, comments, and playlists

### Owner-approved mutations
- Upload video and thumbnail
- Edit video metadata; change visibility; schedule publication
- Reply to comments; hold, delete, or mark spam
- Create, edit, delete playlists; add/remove playlist items

Every mutation must:
1. Check the exact OAuth capability before any API call.
2. Resolve resource IDs and local file paths through typed, app-owned inputs (never model-supplied arbitrary paths or URLs).
3. Build a canonical payload and SHA-256 digest.
4. Obtain a fresh owner approval from a trusted UI/runtime approval broker. Never accept an approval object or `ownerConfirmed` flag from model-generated command JSON.
5. Bind approval to action, resource, exact digest, and expiry; reject replay, mismatch, expiry, cancellation, and missing scope.
6. Persist an audit event without storing OAuth tokens or sensitive comment contents unnecessarily.
7. Return structured operation status and provider resource IDs; never report success before the API confirms it.

## Command and workflow execution

- Keep `/workflow <natural-language request>` as the explicit workflow entry point.
- Convert the request into a validated graph of registered skill IDs and typed inputs. Do not execute shell commands, arbitrary code, arbitrary URLs, or arbitrary file paths.
- Support user-requested composition, branching, parallel independent steps, conditional steps, retries, cancellation, pause/resume, and insertion of a new workflow while another is running.
- A workflow must not be capped at a fixed template or fixed number of specialist roles. Apply resource/time limits as configurable safety budgets, not a hard-coded workflow catalogue.
- Enforce approval at the individual consequential action boundary, including when an action is nested in a workflow.
- Simulate and show the plan before execution when it includes external writes, publishing, deletion, or other consequential actions.

## Automated test matrix

### Specialist unit tests
- Each read operation: happy path, missing scope, malformed input, pagination, output bounds.
- Each mutation operation: happy path with trusted approval; missing/expired/replayed/mismatched approval; missing OAuth scope; invalid resource/file; API failure; cancellation.
- Assert no API mutation is called on every rejected path.

### Workflow tests
- Natural-language command parsing and malformed command rejection.
- Arbitrary composition of registered specialists; dependency ordering; independent parallel execution.
- Conditional branches; dynamic insertion; nested workflow; pause/resume; cancellation.
- Unknown/unregistered skill and untrusted arguments blocked.
- Approval required only at consequential action boundaries; no bypass through nested workflows.
- Failure isolation, retry policy, checkpoint durability, and recovery after process restart.

### Integration and device tests
- Fake HTTP/OAuth integration tests for all API methods and token-refresh failure.
- Contract tests against mocked YouTube Data API responses, including quota/errors and resumable upload.
- Android instrumentation tests for approval UI, secure token storage, process death, and foreground/background execution.
- Live YouTube account tests only after the owner connects an account and explicitly approves the test actions. No real publish/delete/reply test without explicit confirmation.

## Completion gate

Do not mark the engine production-ready until all specialist unit tests and workflow tests pass, CI builds the APK, and the live OAuth/device checks are separately reported. CI success alone does not prove real account execution.
