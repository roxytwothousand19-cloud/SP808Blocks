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
* **`ScopeBlock`**: Captures samples from a single, selectable tap point in the signal chain (VCO/VCF/VCA/Delay/Cho-Fln) and builds a zero-crossing-aligned SVG path string for the oscilloscope display on request.


## Signal Flow Architecture
The Roland SP-808 Virtual Analog Synth algorithm routes audio, modulation, and trigger control signals through dedicated processing pathways:

* **Green Solid Lines (Audio Signal Path):** Audio originates from the Virtual VCO (OSC1, OSC2, Noise Generator, Ring Modulator) or the external input (EXT IN). The signal enters the VCF Mixer, passes through the main filter stage (VCF), feeds into the amplifier stage (VCA), and passes through the master Delay (Dly) and Chorus/Flanger (C/F) blocks before reaching the stereo L/R output.


* **Orange Dashed Lines (LFO Modulation Path):** The Low Frequency Oscillator (LFO) applies cyclical modulation across multiple blocks, controlling pitch and pulse width in the VCO, cutoff frequency in the VCF, and volume tremolo in the VCA.


* **Purple Dashed Lines (Trigger & Pitch Control):** The Synth Common block sends `Note Number` data (pitch) directly to the VCO while broadcasting `Trigger` gate signals to initiate the ADSR Envelopes inside both the VCF and VCA sections.

![Roland SP-808 Synth Flow](src/main/resources/pkg808blocks/gui/svg/Flowchart808.svg)
