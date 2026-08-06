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
}
