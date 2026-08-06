# SP808Blocks

Mono Synth extracted from the Roland SP808.
Goals:
- make it sound as close as possible 
- make it user friendly
- Load patches
- Save patches

## Class Structure (Data Model)

A clean object-oriented approach features a central main class `SynthPatch` that contains instances of all individual module classes.

* **`SynthPatch`**: The container class for a complete preset. It maintains references to all sub-blocks.
* **`SynthCommon`**: Contains performance settings such as `triggerIn`, `velocity`, `noteNumber`, `portamento`, `portaTime`, and `bendRange`.
* **`LfoBlock`**: Contains the LFO waveform (TRI, SQR, SAW, S/H), rate, fade time, and tempo sync.
* **`VcoBlock`**: Includes the settings for OSC1, OSC2 (wave, pulse width, tuning, vibrato), noise, and the ring modulator.
* **`VcfBlock`**: Contains the mixer levels (OSC1, OSC2, Noise, ExtIn, RingMod), filter type, slope, cutoff, resonance, and the Filter Envelope (ADSR).
* **`VcaBlock`**: Contains initial gain, envelope depth, tremolo/LFO depth, and the Volume Envelope (ADSR).
* **`DelayBlock` & `ChorusFlangerBlock`**: Contain the time, feedback, rate, and mode settings for the master effects.

![Roland SP-808 Synth Flow](src/pkg808blocks/gui/Flowchart808.svg)
