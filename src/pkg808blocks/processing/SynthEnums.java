package pkg808blocks.processing;

public final class SynthEnums {
    // Private constructor to prevent instantiation
    private SynthEnums() {} 

    public enum LfoWaveform { TRI, SQR, SAW, SH }
    public enum OscWaveform { TRI, PLS, SAW }
    public enum RingModSource { OSC1, OSC2, NOISE, EXIN }
    public enum FilterType { LPF, BPF, HPF, NOTCH }
    public enum FilterSlope { SLOPE_12DB, SLOPE_24DB }
    public enum DelayMode { MONO, ALT }
    public enum CfMode { CHORS, FLANG }
    public enum ModPhase { NORM, INV }

    /**
     * Tempo Sync-nootwaarde, gedeeld door LfoBlock, DelayBlock en
     * ChorusFlangerBlock. OFF laat het bijbehorende block zijn eigen
     * Rate/Time-knop gebruiken; elke andere waarde levert het aantal
     * kwartnoot-"beats" (t.o.v. bpm) waarop het block moet synchroniseren
     * (triolen = 2/3 van de rechte waarde, gepunt = 1.5x de rechte waarde).
     *
     * Let op: dit is een placeholder-reeks, samengesteld op basis van hoe dit
     * type Tempo Sync-menu op Roland-apparatuur doorgaans is opgebouwd. Nog
     * niet geverifieerd tegen het echte apparaat — waarden en volgorde kunnen
     * nog wijzigen. Delay gebruikt bewust niet BAR_4 (de manual noemt voor
     * Delay een maximum van 2 maten, tegenover 4 maten voor LFO/Chorus-Flanger).
     */
    public enum TempoSyncValue {
        OFF(0.0, "Off"),
        N1_32(0.125, "1/32"),
        N1_16T(1.0 / 6.0, "1/16T"),
        N1_16(0.25, "1/16"),
        N1_8T(1.0 / 3.0, "1/8T"),
        N1_16D(0.375, "1/16."),
        N1_8(0.5, "1/8"),
        N1_4T(2.0 / 3.0, "1/4T"),
        N1_8D(0.75, "1/8."),
        N1_4(1.0, "1/4"),
        N1_2T(4.0 / 3.0, "1/2T"),
        N1_4D(1.5, "1/4."),
        N1_2(2.0, "1/2"),
        N1_2D(3.0, "1/2."),
        BAR_1(4.0, "1/1"),
        BAR_2(8.0, "2/1"),
        BAR_4(16.0, "4/1");

        private final double beats;
        private final String label;

        TempoSyncValue(double beats, String label) {
            this.beats = beats;
            this.label = label;
        }

        /** Duur van één sync-cyclus in kwartnoot-"beats". */
        public double getBeats() {
            return beats;
        }

        /** Weergavetekst zoals getoond op het LCD-scherm, bv. "1/8.". */
        public String getLabel() {
            return label;
        }

        public boolean isOff() {
            return this == OFF;
        }
    }
}
