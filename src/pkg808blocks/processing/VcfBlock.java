public class VcfBlock {
    // Input Mixer Levels (0..100)[cite: 1]
    private int osc1Level = 100;
    private int osc2Level = 0;
    private int noiseLevel = 0;
    private int extInLevel = 0;
    private int ringModLevel = 0;

    // Filter Eigenschappen[cite: 1]
    private FilterType filterType = FilterType.LPF;
    private FilterSlope slope = FilterSlope.SLOPE_24DB;
    private int cutoffFreq = 50;        // 0..100[cite: 1]
    private int resonance = 0;          // 0..100[cite: 1]

    // Filter Envelope (ADSR) & Modulatie[cite: 1]
    private int envDepth = 0;           // -100..+100[cite: 1]
    private int attack = 0;             // 0..100[cite: 1]
    private int decay = 0;              // 0..100[cite: 1]
    private int sustain = 100;          // 0..100[cite: 1]
    private int release = 0;            // 0..100[cite: 1]
    private int lfoDepth = 0;           // 0..100[cite: 1]
    private int extLevFollow = 0;       // -100..+100[cite: 1]
    private boolean cutoffKeyFollow = true;
    private int velocitySens = 0;       // 0..100[cite: 1]

    // Getters en Setters...
}