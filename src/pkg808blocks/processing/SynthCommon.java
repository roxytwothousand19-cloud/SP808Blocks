public class SynthCommon {
    private boolean triggerIn = false;
    private int velocity = 64;       // 0..127[cite: 1]
    private int noteNumber = 60;     // C1 (24) .. G9 (115)[cite: 1]
    private boolean portamento = false;
    private int portamentoTime = 0;  // 0..100[cite: 1]
    private int bendRange = 2;       // 0..12 halfnoten[cite: 1]

    // Valideert of parameters binnen het SP-808 bereik vallen
    public boolean isValid() {
        return velocity >= 0 && velocity <= 127 &&
               portamentoTime >= 0 && portamentoTime <= 100 &&
               bendRange >= 0 && bendRange <= 12;
    }

    // Getters en Setters...
}