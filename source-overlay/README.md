# Source Overlay — Recovery Snapshot

**Status: legacy/recovery snapshot, not the canonical Android build source.**

The repository-root Android project (the `app/`, `build.gradle.kts`, and
`settings.gradle.kts` files at repository root) is the canonical current
project selected by `.github/workflows/android-build.yml` when those files
are present and pass the workflow's required-file checks.

This directory preserves an older source overlay for migration, comparison,
and recovery purposes. It may contain older implementations or configuration
that do not match the current repository-root runtime. In particular, do not
copy files from this directory over the root project or treat its model,
runtime, agent, or UI wiring as current without first reconciling the changes
and running the full Android validation workflow.

## Safe handling

- Make normal application changes in the repository-root `app/` project.
- Keep this overlay intact as a recovery/reference snapshot unless a
  deliberate migration task explicitly updates it.
- Treat the root CI workflow and its selected project path as authoritative.
- A successful CI build is not a substitute for testing the APK on the
  target Infinix HOT 11S / Android 11 device.
