package pkg808blocks.processing;

public final class SynthEnums {
    // Private constructor to prevent instantiation
    private SynthEnums() {}

    /**
     * Enums die via de SVG-bridge met een leesbare tekstwaarde ("label")
     * worden ingesteld, omdat JS geen Java-enums kan aanleveren. Het label
     * komt exact overeen met de tekst in de bijbehorende SVG's data-values
     * attribuut (zie vco.svg, vcf.svg, delay.svg, lfo.svg, chofln.svg).
     */
    public interface Labeled {
        String getLabel();
    }

    public enum LfoWaveform implements Labeled {
        TRI("Tri"), SQR("Sqr"), SAW("Saw"), SH("S&H");
        private final String label;
        LfoWaveform(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum OscWaveform implements Labeled {
        TRI("Tri"), PLS("Pls"), SAW("Saw");
        private final String label;
        OscWaveform(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum RingModSource implements Labeled {
        OSC1("OSC1"), OSC2("OSC2"), NOISE("Noise"), EXIN("ExtIn");
        private final String label;
        RingModSource(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum FilterType implements Labeled {
        LPF("LPF"), BPF("BPF"), HPF("HPF"), NOTCH("NOTCH");
        private final String label;
        FilterType(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum FilterSlope implements Labeled {
        SLOPE_12DB("-12dB"), SLOPE_24DB("-24dB");
        private final String label;
        FilterSlope(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum DelayMode implements Labeled {
        MONO("Mono"), ALT("Alt");
        private final String label;
        DelayMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum CfMode implements Labeled {
        CHORS("Chorus"), FLANG("Flanger");
        private final String label;
        CfMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    public enum ModPhase implements Labeled {
        NORM("Norm"), INV("Inv");
        private final String label;
        ModPhase(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /**
     * Tempo-sync nootwaarden voor Delay/LFO/Chorus-Flanger (de "Tempo Sync"-
     * dropdowns in delay.svg / lfo.svg / chofln.svg). getBeats() geeft de
     * duur van de gekozen nootwaarde in kwartnoot-beats: 1/4 = 1.0, 1/2 =
     * 2.0, een triplet is 2/3 van de rechte waarde, een dotted noot is 1.5x.
     */
    public enum TempoSyncValue implements Labeled {
        OFF("Off", 1.0),
        N1_32("1/32", 0.125),
        N1_16T("1/16T", 0.16666667),
        N1_16("1/16", 0.25),
        N1_8T("1/8T", 0.33333334),
        N1_16D("1/16.", 0.375),
        N1_8("1/8", 0.5),
        N1_4T("1/4T", 0.66666667),
        N1_8D("1/8.", 0.75),
        N1_4("1/4", 1.0),
        N1_2T("1/2T", 1.33333334),
        N1_4D("1/4.", 1.5),
        N1_2("1/2", 2.0),
        N1_2D("1/2.", 3.0),
        N1_1("1/1", 4.0),
        N2_1("2/1", 8.0),
        N4_1("4/1", 16.0);

        private final String label;
        private final double beats;

        TempoSyncValue(String label, double beats) {
            this.label = label;
            this.beats = beats;
        }

        /** True als Tempo Sync uitstaat (de handmatige Rate/Time-knop geldt dan). */
        public boolean isOff() {
            return this == OFF;
        }

        /** Duur van deze nootwaarde in kwartnoot-beats. Niet zinvol als isOff(). */
        public double getBeats() {
            return beats;
        }

        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /**
     * "Trig" (Trigger) van de Step Modulator: bepaalt hoe de stap-progressie
     * zich gedraagt bij het indrukken van [STEP MOD] (zie manual hoofdstuk 11,
     * "Changes in the Performance of the Step Modulator Made with the 'Trig'
     * Setting", p.154).
     */
    public enum TrigMode implements Labeled {
        /** Eén stap per druk op [STEP MOD]. */
        ONE_STEP("1STEP"),
        /** Eén volledige doorloop per druk op [STEP MOD]; nogmaals drukken tijdens het lopen stopt hem. */
        SINGLE("SINGLE"),
        /** Blijft herhalen tot [STEP MOD] nogmaals wordt ingedrukt. */
        REPEAT("REPEAT"),
        /** Song-gebonden: begint opnieuw bij elke maatstreep, stopt als de song stopt. */
        MEAS("MEAS"),
        /** Song-gebonden: loopt/herhaalt mee zolang de song speelt. */
        SNG_PLY("SngPLY");

        private final String label;
        TrigMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /**
     * "Gate.T" van de Step Modulator: bepaalt hoe lang "TriggerIn" per stap
     * aan blijft staan (manual p.155/158). EXTN = geen per-stap aan/uit;
     * PERCENT = aan/uit-verhouding binnen elke stap (percentage apart, zie
     * StepModulatorBlock#getGateTimePercent()); LINK = aan zolang de Step
     * Modulator loopt, uit zodra hij stopt.
     */
    public enum GateTimeMode implements Labeled {
        EXTN("EXTN"), PERCENT("%"), LINK("LINK");
        private final String label;
        GateTimeMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /**
     * "BPM" van de Step Modulator: SONG synchroniseert met het songtempo,
     * FIXED gebruikt een los ingesteld tempo (20.0–500.0, manual p.155).
     */
    public enum StepTempoMode implements Labeled {
        SONG("SONG"), FIXED("FIXED");
        private final String label;
        StepTempoMode(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /** Aftappunt voor de oscilloscoop: welk blok's uitgaande sample vastgelegd wordt. */
    public enum ScopeSource implements Labeled {
        VCO("VCO"), VCF("VCF"), VCA("VCA"), DELAY("DELAY"), CHOFLN("CHO/FLN");
        private final String label;
        ScopeSource(String label) { this.label = label; }
        @Override public String getLabel() { return label; }
        @Override public String toString() { return label; }
    }

    /**
     * Zoekt de enum-constante van {@code enumClass} waarvan het label
     * (case-insensitief) overeenkomt met {@code label}. Gebruikt door de
     * String-overloads die elk blok aanbiedt t.b.v. de SVG-bridge.
     */
    public static <E extends Enum<E> & Labeled> E fromLabel(Class<E> enumClass, String label) {
        if (label != null) {
            for (E constant : enumClass.getEnumConstants()) {
                if (constant.getLabel().equalsIgnoreCase(label)) {
                    return constant;
                }
            }
        }
        throw new IllegalArgumentException(
                "Onbekende " + enumClass.getSimpleName() + "-waarde: " + label);
    }
}
