package pkg808blocks.processing;

public class DelayBlock {
    private DelayMode mode = DelayMode.MONO;
    private int timeMs = 100;           // 1..2400 ms (MONO), 1..1200 ms (ALT)[cite: 1]
    private int feedback = 0;           // 0..100[cite: 1]
    private boolean tempoSync = false;
    private int fxLevel = 50;           // 0..100[cite: 1]
    private int dryLevel = 100;         // 0..100[cite: 1]

    // Getters en Setters...
}

public class ChorusFlangerBlock {
    private CfMode mode = CfMode.CHORS;
    private ModPhase phase = ModPhase.NORM;
    private int rate = 50;              // 0..100[cite: 1]
    private int depth = 50;             // 0..100[cite: 1]
    private int manual = 50;            // 0..100 (Alleen bij Flanger)[cite: 1]
    private int resonance = 0;          // 0..100 (Alleen bij Flanger)[cite: 1]
    private boolean tempoSync = false;

    // Getters en Setters...
}