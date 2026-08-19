package pkg808blocks.processing;

import pkg808blocks.interfaces.SignalProcessor;

public class VcaBlock implements SignalProcessor {
    private int initialGain = 0;        // 0..100[cite: 1]
    private int envDepth = 100;         // 0..200[cite: 1]

    // Volume Envelope (ADSR)[cite: 1]
    private int attack = 0;             // 0..100[cite: 1]
    private int decay = 0;              // 0..100[cite: 1]
    private int sustain = 100;          // 0..100[cite: 1]
    private int release = 0;            // 0..100[cite: 1]

    // Modulatie[cite: 1]
    private int lfoDepth = 0;           // 0..100 (Tremolo)[cite: 1]
    private int extLevFollow = 0;       // 0..100[cite: 1]
    private int velocitySens = 0;       // 0..100[cite: 1]

    // Getters en Setters...
}