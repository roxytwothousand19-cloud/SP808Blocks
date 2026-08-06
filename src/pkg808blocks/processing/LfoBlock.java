package pkg808blocks.processing;

public class LfoBlock {

    private int fadeTime = 0;       // 0..100[cite: 1]
    private int rate = 50;          // 0..100[cite: 1]
    private LfoWaveform waveform = LfoWaveform.TRI;
    private boolean tempoSync = false;

    // Berekent de werkelijke frequentie in Hz op basis van de rate (0.1 Hz tot 20 Hz)[cite: 1]
    public double getRateInHz() {
        if (tempoSync) return -1.0; // In sync-modus bepaalt het tempo de snelheid[cite: 1]
        return 0.1 + (rate / 100.0) * (20.0 - 0.1); //[cite: 1]
    }

    // Getters en Setters...
}