# Recovery audit — 0.3
Confirmed from repository review:
- Previous build checked APK packaging, not device inference. Old runtime used ProcessBuilder against an executable renamed .so. Not a reproduced physical-device crash; replaced by JNI and explicit runtime diagnostics/self-test.
- Previous model extraction could consume another full model-sized copy and did not verify extracted SHA. Added space and SHA checks.
- Source role changed before asynchronous import success; stale backing/reference could be reused. Role now committed after successful load, unrelated tracks cleared.
- Wrong source type remained visible when switching workspace; incompatible panels now hidden. Underlying Activity architecture still shared.
- Previous UI was generic; web gets new responsive desktop/mobile interface, Android receives neutral design and diagnostics, not full Compose migration.
- Existing DSP mono/22.05 kHz, 120 s, limited reference matching, no genuine separation. These are outstanding.
- Existing native agent supports preset edits/generation only. Web adds browser inference with generation/edit/beat actions, worker-backed analysis, stereo offline processing and local library.
Validation: CI builds/tests and browser smoke checks are required; physical Android and WebGPU inference require suitable devices. No claim of completion based on packaging.
