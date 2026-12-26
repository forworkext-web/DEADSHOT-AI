# DEADSHOT Ω Cognitive Kernel

This document records the first executable Ω cognition increment.

## Counterfactual scenario planning

The existing Digital Twin can accept up to 32 explicitly supplied scenario branches. Each branch carries:
- a unique identifier;
- a caller-supplied probability;
- a signed utility value on a common caller-defined scale;
- explicit assumptions;
- optional evidence references; and
- a probability provenance label: measured, owner estimate, or model estimate.

Probabilities must sum to 1.0 within a small tolerance. The planner computes expected utility, risk-adjusted utility, best/worst cases, standard deviation, expected downside and evidence coverage. It does not invent probabilities or claim to predict the real world. Model-estimated probabilities are surfaced as warnings.

Qwen can propose scenario inputs through the allowlisted parser, but these values remain attributed estimates until independently verified. The host still controls permissions, project scope and approvals.

## Cognitive recovery

Failure Prevention now delegates recovery advice to a separate planner. Automatic retry is recommended only when all of these are true:
- the failure is transient;
- the operation is idempotent;
- the checkpoint is authenticated;
- the attempt limit has not been reached;
- no external side effect may already have occurred; and
- no owner approval is required.

If an external effect may have happened, the planner recommends reconciliation first. Model-provided failure JSON cannot attest to checkpoint authenticity or prove that an external side effect did not happen; the parser forces those trust fields to conservative defaults.

The planner returns advice only. It does not itself retry, resume, reconcile, approve or modify external state.

## Device and model constraints

This increment adds no LLM, no parallel model context, and no new Superpower ID. Qwen3-1.7B remains the sole local Master Brain. All analysis is bounded and deterministic once its inputs are supplied, making it suitable for staged use on memory-constrained Android devices.

## Verification

Unit tests cover scenario mathematics, malformed probability mass, Digital Twin integration, safe recovery branches, and parser trust boundaries. Android CI and physical-device validation remain required before release acceptance.

## Operational self-model

The existing Intent Prediction Superpower accepts the exact text command `capability report`. The host reports each registered Superpower's current adapter readiness (available, provider required, setup required, or disabled). This is an inventory of wired adapters, not a measurement of general intelligence or task quality. The report explicitly warns that an available adapter does not guarantee production readiness or independent verification.
