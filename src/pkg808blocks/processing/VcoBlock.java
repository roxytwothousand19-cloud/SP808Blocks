package pkg808blocks.processing;

public class VcoBlock {
    // OSC1[cite: 1]
    private boolean osc1KeyFollow = true;
    private OscWaveform osc1Wave = OscWaveform.SAW;
    private int osc1PulseWidth = 0;     // 0..100[cite: 1]
    private int osc1Pwm = 0;            // 0..100[cite: 1]
    private int osc1Coarse = 0;         // -24..+24[cite: 1]
    private int osc1Fine = 0;           // -100..+100 cents[cite: 1]
    private int osc1VibratoDepth = 0;   // 0..100[cite: 1]
    private int osc1CrossMod = 0;       // 0..100[cite: 1]

    // OSC2[cite: 1]
    private boolean osc2KeyFollow = true;
    private OscWaveform osc2Wave = OscWaveform.SAW;
    private int osc2PulseWidth = 0;     // 0..100[cite: 1]
    private int osc2Pwm = 0;            // 0..100[cite: 1]
    private int osc2Coarse = 0;         // -24..+24[cite: 1]
    private int osc2Fine = 0;           // -100..+100 cents[cite: 1]
    private int osc2VibratoDepth = 0;   // 0..100[cite: 1]

    // Ring Modulator[cite: 1]
    private RingModSource ringModSrc1 = RingModSource.OSC1;
    private RingModSource ringModSrc2 = RingModSource.OSC2;

    // Getters en Setters...
}