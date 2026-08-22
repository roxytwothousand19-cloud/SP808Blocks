package pkg808blocks.processing;

public final class SynthEnums {
    // Private constructor to prevent instantiation
    private SynthEnums() {}

    /**
     * Geïmplementeerd door elke enum die via de SVG-bridge als String
     * (het "label" zoals getoond op het LCD-scherm en gebruikt in een
     * SVG-control's data-values-lijst) gezet moet kunnen worden. De
     * JS/Java-bridge van JavaFX kan geen eigen enum-types automatisch
     * omzetten, dus elke blok-setter voor zo'n enum krijgt een
     * String-overload die {@link #fromLabel(Class, String)} gebruikt.
     */
    public interface Labeled {
        String getLabel();
    }

    /** Zoekt de enum-waarde van {@code type} waarvan getLabel() overeenkomt met {@code label} (hoofdletterongevoelig). */
    public static <E extends Enum<E> & Labeled> E fromLabel(Class<E> type, String label) {
        if (label != null) {
            for (E e : type.getEnumConstants()) {
                if (e.getLabel().equalsIgnoreCase(label)) {
                    return e;
                }
            }
        }
        throw new IllegalArgumentException("Onbekende waarde '" + label + "' voor " + type.getSimpleName());
    }

    public enum LfoWaveform implements Labeled {
        TRI("Tri"), SQR("Sqr"), SAW("Saw"), SH("S&H");

        private final String label;
        LfoWaveform(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum OscWaveform implements Labeled {
        TRI("Tri"), PLS("Pls"), SAW("Saw");

        private final String label;
        OscWaveform(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum RingModSource implements Labeled {
        OSC1("OSC1"), OSC2("OSC2"), NOISE("Noise"), EXIN("ExtIn");

        private final String label;
        RingModSource(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum FilterType implements Labeled {
        LPF("LPF"), BPF("BPF"), HPF("HPF"), NOTCH("NOTCH");

        private final String label;
        FilterType(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum FilterSlope implements Labeled {
        SLOPE_12DB("-12dB"), SLOPE_24DB("-24dB");

        private final String label;
        FilterSlope(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum DelayMode implements Labeled {
        MONO("Mono"), ALT("Alt");

        private final String label;
        DelayMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum CfMode implements Labeled {
        CHORS("Chorus"), FLANG("Flanger");

        private final String label;
        CfMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

    public enum ModPhase implements Labeled {
        NORM("Norm"), INV("Inv");

        private final String label;
        ModPhase(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
    }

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
    public enum TempoSyncValue implements Labeled {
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
        @Override
        public String getLabel() {
            return label;
        }

        public boolean isOff() {
            return this == OFF;
        }
    }
}
