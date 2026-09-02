package pkg808blocks.processing;

import java.util.Random;

import pkg808blocks.interfaces.SignalGenerator;
import pkg808blocks.processing.SynthEnums.OscWaveform;
import pkg808blocks.processing.SynthEnums.RingModSource;

public class VcoBlock implements SignalGenerator {

    // OSC1
    private volatile boolean osc1KeyFollow = true;
    private volatile OscWaveform osc1Wave = OscWaveform.SAW;
    private volatile int osc1PulseWidth = 0;     // 0..100
    private volatile int osc1Pwm = 0;            // 0..100
    private volatile int osc1Coarse = 0;         // -24..+24
    private volatile int osc1Fine = 0;           // -100..+100 cents
    private volatile int osc1VibratoDepth = 0;   // 0..100
    private volatile int osc1CrossMod = 0;       // 0..100

    // OSC2
    private volatile boolean osc2KeyFollow = true;
    private volatile OscWaveform osc2Wave = OscWaveform.SAW;
    private volatile int osc2PulseWidth = 0;     // 0..100
    private volatile int osc2Pwm = 0;            // 0..100
    private volatile int osc2Coarse = 0;         // -24..+24
    private volatile int osc2Fine = 0;           // -100..+100 cents
    private volatile int osc2VibratoDepth = 0;   // 0..100

    // Ring Modulator
    private volatile RingModSource ringModSrc1 = RingModSource.OSC1;
    private volatile RingModSource ringModSrc2 = RingModSource.OSC2;

    // Referentiestemming: synthesizersounds zijn getuned op A4 = 440.0 Hz.
    // Voor A4 = 442 Hz zet je de Fine-referentie van OSC1/OSC2 niet op 0, maar op +8 (zie manual).
    private static final double A4_FREQUENCY = 440.0;
    private static final int A4_NOTE_NUMBER = 69; // MIDI-standaard: A4 = noot 69

    // Note Number komt uit Synth Common; PitchKF bepaalt of OSC1/OSC2 hierop volgen.
    private SynthCommon common;

    // LFO wordt gebruikt voor Vibrato (OSC1/OSC2) en PWM (alleen OSC1),
    // zoals de manual beschrijft: "this set the depth which the LFO vibrates the pulse width".
    private LfoBlock lfo;

    // Externe input voor de ring modulator ("ExtIn")
    private volatile float externalInput = 0f;

    // Interne runtime-state
    private volatile double sampleRate = 44100.0;
    private double osc1Phase = 0.0;
    private double osc2Phase = 0.0;
    private double noisePhase = 1.0; // dwingt direct een eerste sample-and-hold noise-waarde af
    private float noiseValue = 0f;
    private final Random random = new Random();

    @Override
    public float generate() {
        double lfoValue = (lfo != null) ? lfo.generate() : 0.0;

        int note = (common != null) ? common.getNoteNumber() : 60;
        double osc1Freq = computeFrequency(note, osc1KeyFollow, osc1Coarse, osc1Fine);
        double osc2Freq = computeFrequency(note, osc2KeyFollow, osc2Coarse, osc2Fine);

        // Vibrato: LFO moduleert de pitch van OSC1/OSC2, diepte per oscillator apart instelbaar.
        osc1Freq *= Math.pow(2.0, (lfoValue * (osc1VibratoDepth / 100.0)) / 12.0);
        osc2Freq *= Math.pow(2.0, (lfoValue * (osc2VibratoDepth / 100.0)) / 12.0);

        // Cross Modulation: OSC2 moduleert de pitch van OSC1 (geen cross mod op OSC2).
        double osc2PreviewValue = computeWaveform(osc2Wave, osc2Phase, osc2PulseWidth, 0.0);
        if (osc1CrossMod > 0) {
            double xModAmount = (osc1CrossMod / 100.0) * osc2PreviewValue;
            osc1Freq *= Math.pow(2.0, xModAmount);
        }

        // PWM: alleen effectief wanneer OSC1-golfvorm "Pul" (pulse) is.
        double osc1PwmAmount = (osc1Wave == OscWaveform.PLS)
                ? (osc1Pwm / 100.0) * lfoValue
                : 0.0;

        double osc1Value = computeWaveform(osc1Wave, osc1Phase, osc1PulseWidth, osc1PwmAmount);
        double osc2Value = osc2PreviewValue;

        // Fases ophogen voor de volgende sample
        osc1Phase = advancePhase(osc1Phase, osc1Freq);
        osc2Phase = advancePhase(osc2Phase, osc2Freq);

        // Noise generator: witte ruis, ververst elke sample
        noiseValue = (random.nextFloat() * 2f) - 1f;

        double ringInput1 = resolveRingModSource(ringModSrc1, osc1Value, osc2Value);
        double ringInput2 = resolveRingModSource(ringModSrc2, osc1Value, osc2Value);
        double ringModValue = ringInput1 * ringInput2;

        // De VCO-uitgang stelt de mixer in het VCF-block in staat om OSC1, OSC2,
        // noise en ring modulator apart te mengen; hier leveren we de som als
        // eenvoudige gecombineerde uitgang van het block.
        double mixed = osc1Value + osc2Value + noiseValue + ringModValue;

        return (float) clamp(mixed / 4.0, -1.0, 1.0);
    }

    private double computeFrequency(int note, boolean keyFollow, int coarse, int fine) {
        int effectiveNote = keyFollow ? note : A4_NOTE_NUMBER;
        double semitoneOffset = (effectiveNote - A4_NOTE_NUMBER) + coarse + (fine / 100.0);
        return A4_FREQUENCY * Math.pow(2.0, semitoneOffset / 12.0);
    }

    private double advancePhase(double phase, double freqHz) {
        double next = phase + (freqHz / sampleRate);
        if (next >= 1.0) {
            next -= Math.floor(next);
        }
        return next;
    }

    private double computeWaveform(OscWaveform wave, double phase, int pulseWidth, double pwmAmount) {
        switch (wave) {
            case TRI:
                // Driehoekgolf: -1 -> 1 -> -1
                return 4.0 * Math.abs(phase - Math.floor(phase + 0.5)) - 1.0;
            case SAW:
                // Zaagtandgolf: -1 -> 1
                return 2.0 * (phase - Math.floor(phase + 0.5));
            case PLS:
                // Pulsgolf: pulsbreedte + PWM-modulatie door de LFO.
                // Width=0 -> smalle puls (dicht bij 0% duty cycle),
                // Width=100 -> brede puls (dicht bij 100% duty cycle), conform de afbeeldingen in de manual.
                double dutyCycle = clamp((pulseWidth / 100.0) + pwmAmount, 0.01, 0.99);
                return (phase < dutyCycle) ? 1.0 : -1.0;
            default:
                return 0.0;
        }
    }

    private double resolveRingModSource(RingModSource source, double osc1Value, double osc2Value) {
        switch (source) {
            case OSC1:
                return osc1Value;
            case OSC2:
                return osc2Value;
            case NOISE:
                return noiseValue;
            case EXIN:
                return externalInput;
            default:
                return 0.0;
        }
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    // Getters en Setters...

    public boolean isOsc1PitchKf() {
        return osc1KeyFollow;
    }

    public void setOsc1PitchKf(boolean osc1KeyFollow) {
        this.osc1KeyFollow = osc1KeyFollow;
    }

    public OscWaveform getOsc1Wave() {
        return osc1Wave;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder — zie de toelichting bij LfoBlock.setWaveformEnum(...).
     */
    public void setOsc1WaveEnum(OscWaveform osc1Wave) {
        this.osc1Wave = osc1Wave;
    }

    /** String-overload voor de SVG-bridge: JS kan geen OscWaveform-enum aanleveren. */
    public void setOsc1Wave(String label) {
        setOsc1WaveEnum(SynthEnums.fromLabel(OscWaveform.class, label));
    }

    public int getOsc1Width() {
        return osc1PulseWidth;
    }

    public void setOsc1Width(int osc1PulseWidth) {
        this.osc1PulseWidth = clampInt(osc1PulseWidth, 0, 100);
    }

    public int getOsc1Pwm() {
        return osc1Pwm;
    }

    public void setOsc1Pwm(int osc1Pwm) {
        this.osc1Pwm = clampInt(osc1Pwm, 0, 100);
    }

    public int getOsc1Coarse() {
        return osc1Coarse;
    }

    public void setOsc1Coarse(int osc1Coarse) {
        this.osc1Coarse = clampInt(osc1Coarse, -24, 24);
    }

    public int getOsc1Fine() {
        return osc1Fine;
    }

    public void setOsc1Fine(int osc1Fine) {
        this.osc1Fine = clampInt(osc1Fine, -100, 100);
    }

    public int getOsc1VibratoDepth() {
        return osc1VibratoDepth;
    }

    public void setOsc1VibratoDepth(int osc1VibratoDepth) {
        this.osc1VibratoDepth = clampInt(osc1VibratoDepth, 0, 100);
    }

    public int getOsc1XMod() {
        return osc1CrossMod;
    }

    public void setOsc1XMod(int osc1CrossMod) {
        this.osc1CrossMod = clampInt(osc1CrossMod, 0, 100);
    }

    public boolean isOsc2PitchKf() {
        return osc2KeyFollow;
    }

    public void setOsc2PitchKf(boolean osc2KeyFollow) {
        this.osc2KeyFollow = osc2KeyFollow;
    }

    public OscWaveform getOsc2Wave() {
        return osc2Wave;
    }

    /** Zie de toelichting bij setOsc1WaveEnum(...): geen gelijknamige overload. */
    public void setOsc2WaveEnum(OscWaveform osc2Wave) {
        this.osc2Wave = osc2Wave;
    }

    /** String-overload voor de SVG-bridge: JS kan geen OscWaveform-enum aanleveren. */
    public void setOsc2Wave(String label) {
        setOsc2WaveEnum(SynthEnums.fromLabel(OscWaveform.class, label));
    }

    public int getOsc2Width() {
        return osc2PulseWidth;
    }

    public void setOsc2Width(int osc2PulseWidth) {
        this.osc2PulseWidth = clampInt(osc2PulseWidth, 0, 100);
    }

    public int getOsc2Pwm() {
        return osc2Pwm;
    }

    public void setOsc2Pwm(int osc2Pwm) {
        this.osc2Pwm = clampInt(osc2Pwm, 0, 100);
    }

    public int getOsc2Coarse() {
        return osc2Coarse;
    }

    public void setOsc2Coarse(int osc2Coarse) {
        this.osc2Coarse = clampInt(osc2Coarse, -24, 24);
    }

    public int getOsc2Fine() {
        return osc2Fine;
    }

    public void setOsc2Fine(int osc2Fine) {
        this.osc2Fine = clampInt(osc2Fine, -100, 100);
    }

    public int getOsc2VibratoDepth() {
        return osc2VibratoDepth;
    }

    public void setOsc2VibratoDepth(int osc2VibratoDepth) {
        this.osc2VibratoDepth = clampInt(osc2VibratoDepth, 0, 100);
    }

    public RingModSource getRingModSrc1() {
        return ringModSrc1;
    }

    /** Zie de toelichting bij setOsc1WaveEnum(...): geen gelijknamige overload. */
    public void setRingModSrc1Enum(RingModSource ringModSrc1) {
        this.ringModSrc1 = ringModSrc1;
    }

    /** String-overload voor de SVG-bridge: JS kan geen RingModSource-enum aanleveren. */
    public void setRingModSrc1(String label) {
        setRingModSrc1Enum(SynthEnums.fromLabel(RingModSource.class, label));
    }

    public RingModSource getRingModSrc2() {
        return ringModSrc2;
    }

    /** Zie de toelichting bij setOsc1WaveEnum(...): geen gelijknamige overload. */
    public void setRingModSrc2Enum(RingModSource ringModSrc2) {
        this.ringModSrc2 = ringModSrc2;
    }

    /** String-overload voor de SVG-bridge: JS kan geen RingModSource-enum aanleveren. */
    public void setRingModSrc2(String label) {
        setRingModSrc2Enum(SynthEnums.fromLabel(RingModSource.class, label));
    }


    public LfoBlock getLfo() {
        return lfo;
    }

    public void setLfo(LfoBlock lfo) {
        this.lfo = lfo;
    }

    public SynthCommon getCommon() {
        return common;
    }

    public void setCommon(SynthCommon common) {
        this.common = common;
    }

    public float getExternalInput() {
        return externalInput;
    }

    public void setExternalInput(float externalInput) {
        this.externalInput = externalInput;
    }

    public double getSampleRate() {
        return sampleRate;
    }

    public void setSampleRate(double sampleRate) {
        this.sampleRate = sampleRate;
    }

    private int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}