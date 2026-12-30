# Photo Studio model audit and optimization

## Current implementation truth

The app currently bundles and executes the Apache-2.0 EDSR x4 LiteRT model,
not Real-ESRGAN. The existing tile planner was historically named
RealEsrganTilePlanner, but the active model file and CI bundler identify EDSR.
Do not label this runtime as Real-ESRGAN.

The EDSR graph expects NCHW float32 RGB tensors
[1,3,128,128] -> [1,3,512,512]. It currently uses the LiteRT CPU accelerator,
two CPU threads, bounded decode dimensions and overlapping 128-pixel tiles.

## Optimization delivered

The redundant zero-filled warm-up tile inference was removed. Tensor shape is
now validated against the first actual source tile. This avoids one complete
model invocation for every photo without changing model weights or output
contract. Existing tile planner tests continue to be the coverage contract.

## Real-ESRGAN remains a separate implementation task

A genuine Real-ESRGAN engine needs an actual pinned model artifact, license and
provenance review, compatible Android runtime, tensor/layout verification,
tiling/overlap tests, memory budget and measured latency/quality results on the
target Infinix HOT 11S. None of those are provided by merely renaming the EDSR
tile planner. This change deliberately keeps the correct EDSR identity visible
until those release gates are met.
