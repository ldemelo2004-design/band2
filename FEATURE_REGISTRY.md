# Canonical features
| Feature | Location | Implementation |
|---|---|---|
| Beat-to-preset | Presets / Preset Lab | PresetLab.create + MusicFeatures; up to 10 stored candidates; optional dry vocal preview |
| Reference | Presets / Reference | StudioDSP.match; tonal/dynamic approximation, not source separation |
| Voice to Music | Studio | AudioEngine.instrumental, adaptive grid, DSP |
| Preset edit | Workspace results | StudioDSP.valid, applyPreset |
| Conversation | Intelligence | LocalAI.converse, persisted history, measured context, bounded preset patch and generation actions |
| Export | Workspace results | ZIP, WAV, MIDI, JSON |
| Save | Workspace results | local preset files or one legacy project |
| Library | Library | view saved presets / open previous project |
