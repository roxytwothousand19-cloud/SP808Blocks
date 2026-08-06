## Signal Flow Architecture

The Roland SP-808 Virtual Analog Synth algorithm routes audio, modulation, and trigger control signals through dedicated processing pathways:

* **Green Solid Lines (Audio Signal Path):** Audio originates from the Virtual VCO (OSC1, OSC2, Noise Generator, Ring Modulator) or the external input (EXT IN). The signal enters the VCF Mixer, passes through the main filter stage (VCF), feeds into the amplifier stage (VCA), and passes through the master Delay (Dly) and Chorus/Flanger (C/F) blocks before reaching the stereo L/R output.


* **Orange Dashed Lines (LFO Modulation Path):** The Low Frequency Oscillator (LFO) applies cyclical modulation across multiple blocks, controlling pitch and pulse width in the VCO, cutoff frequency in the VCF, and volume tremolo in the VCA.


* **Purple Dashed Lines (Trigger & Pitch Control):** The Synth Common block sends `Note Number` data (pitch) directly to the VCO while broadcasting `Trigger` gate signals to initiate the ADSR Envelopes inside both the VCF and VCA sections.