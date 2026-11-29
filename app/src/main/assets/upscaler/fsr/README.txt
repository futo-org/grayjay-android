AMD FidelityFX FSR 1.0, MIT license (notice included in both headers).
Source: https://github.com/GPUOpen-Effects/FidelityFX-FSR
Pinned revision: a21ffb8f6c13233ba336352bdff293894c706575
Files: ffx-fsr/ffx_a.h and ffx-fsr/ffx_fsr1.h

ffx_a.h is unmodified. Three zero assignments in FsrEasuCon/FsrRcasCon
use 0u instead of 0 for strict OpenGL ES integer typing. The algorithm
is otherwise unmodified. Wrappers use full-precision EASU then RCAS,
screen-fit dimensions in the video orientation, RCAS sharpness 0.2 stops,
and clamped texture borders.
No half-float extensions, OpenCL, neural runtime or model weights needed.
