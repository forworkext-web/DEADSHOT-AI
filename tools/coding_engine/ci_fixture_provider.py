#!/usr/bin/env python3
"""Deterministic test-only patch provider for the real isolated repair-loop smoke test.

This fixture is never used for user code changes. It proves the orchestration,
Git worktree, path gate, network-isolated worker and fixed Gradle validation
without pretending that a mock response is a Qwen-generated repair.
"""
from __future__ import annotations

import json
import sys

request = json.load(sys.stdin)
if request.get("protocol") != "deadshot-coding-repair-v1":
    raise SystemExit("unexpected repair-loop protocol")
if not request.get("task", "").startswith("CI-only isolated repair-loop smoke test"):
    raise SystemExit("fixture provider only accepts its dedicated smoke-test task")

path = "app/src/main/java/com/deadshot/ai/core/coding/RepairLoopSmoke.kt"
patch = f"""diff --git a/{path} b/{path}
new file mode 100644
index 0000000..0000000
--- /dev/null
+++ b/{path}
@@ -0,0 +1,6 @@
+package com.deadshot.ai.core.coding
+
+/** Temporary compile target used only inside the disposable repair-loop worktree. */
+internal object RepairLoopSmoke {{
+    const val VERIFIED: Boolean = true
+}}
"""
print(json.dumps({"patch": patch}))
