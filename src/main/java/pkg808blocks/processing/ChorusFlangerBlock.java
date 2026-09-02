package pkg808blocks.processing;

import pkg808blocks.interfaces.SignalProcessor;
import pkg808blocks.processing.SynthEnums.CfMode;
import pkg808blocks.processing.SynthEnums.ModPhase;
import pkg808blocks.processing.SynthEnums.TempoSyncValue;

/**
 * Chorus/Flanger-blok op basis van een kort gemoduleerde delay-lijn.
 *
 * Chorus : vaste basisvertraging (~20 ms) die met een lage LFO-snelheid
 *          licht wordt gemoduleerd. Geen feedback ("resonance" en "manual"
 *          hebben geen effect in deze modus, conform de manual).
 * Flanger: korte, door "manual" ingestelde basisvertraging (0,5-10 ms) die
 *          wordt gemoduleerd en teruggekoppeld ("resonance"), waardoor een
 *          kam-/comb-filter ontstaat met het karakteristieke metalige geluid.
 *
 * process(float) verwerkt één mono-kanaal (de interface-verplichting).
 * processStereo(float, float) is een uitbreiding die de "Modulation L-R
 * Phase"-parameter daadwerkelijk gebruikt: de LFO van het rechterkanaal
 * loopt in fase (NORM) of in tegenfase (INV, +180°) t.o.v. het linkerkanaal.
 */
public class ChorusFlangerBlock implements SignalProcessor {

    private static final int SAMPLE_RATE = 44100; // Hz
    private static final int BUFFER_SIZE = (int) (SAMPLE_RATE * 0.05) + 2; // ~50 ms marge

    private static final float CHORUS_BASE_DELAY_MS = 20f;
    private static final float CHORUS_DEPTH_MS_MAX = 10f;   // max. modulatie-zwaai (piek-tot-piek)

    private static final float FLANGER_MANUAL_MIN_MS = 0.5f;
    private static final float FLANGER_MANUAL_MAX_MS = 10f;
    private static final float FLANGER_DEPTH_FACTOR_MAX = 0.9f; // fractie van centerdelay
    private static final float RESONANCE_MAX_FEEDBACK = 0.95f;   // stabiliteitsgrens comb-filter

    private static final float RATE_HZ_MIN = 0.05f;
    private static final float RATE_HZ_MAX_CHORUS = 5f;
    private static final float RATE_HZ_MAX_FLANGER = 10f;

    private final float[] bufferL = new float[BUFFER_SIZE];
    private final float[] bufferR = new float[BUFFER_SIZE];
    private int writeIndexL = 0;
    private int writeIndexR = 0;
    private float lfoPhase = 0f; // radialen, 0..2*PI

    private volatile CfMode mode = CfMode.CHORS;
    private volatile ModPhase phase = ModPhase.NORM;
    private volatile int rate = 50;        // 0..100
    private volatile int depth = 50;       // 0..100
    private volatile int manual = 50;      // 0..100 (alleen Flanger)
    private volatile int resonance = 0;    // 0..100 (alleen Flanger)
    private volatile TempoSyncValue tempoSync = TempoSyncValue.OFF;
    private volatile double bpm = 120.0;   // songtempo waarop gesynchroniseerd wordt zolang tempoSync niet OFF is

    @Override
    public float process(float input) {
        float lfoValue = (float) Math.sin(lfoPhase);
        float out = processChannel(input, bufferL, writeIndexL, lfoValue);
        writeIndexL = (writeIndexL + 1) % bufferL.length;
        advanceLfo();
        return out;
    }

    /**
     * Stereo-uitbreiding die de L-R faseparameter benut. Elke aanroep is één
     * tijdstap: de gedeelde LFO wordt precies één keer per aanroep opgeschoven.
     */
    public float[] processStereo(float inputL, float inputR) {
        float phaseOffset = (phase == ModPhase.INV) ? (float) Math.PI : 0f;
        float lfoL = (float) Math.sin(lfoPhase);
        float lfoR = (float) Math.sin(lfoPhase + phaseOffset);

        float outL = processChannel(inputL, bufferL, writeIndexL, lfoL);
        float outR = processChannel(inputR, bufferR, writeIndexR, lfoR);

        writeIndexL = (writeIndexL + 1) % bufferL.length;
        writeIndexR = (writeIndexR + 1) % bufferR.length;
        advanceLfo();

        return new float[] { outL, outR };
    }

    // ---------------------------------------------------------------
    // Interne DSP-hulpfuncties
    // ---------------------------------------------------------------

    private float processChannel(float input, float[] buffer, int writeIndex, float lfoValue) {
        float baseDelayMs;
        float depthMs;
        float feedbackCoef;

        if (mode == CfMode.CHORS) {
            baseDelayMs = CHORUS_BASE_DELAY_MS;
            depthMs = (depth / 100f) * (CHORUS_DEPTH_MS_MAX / 2f);
            feedbackCoef = 0f; // manual/resonance zonder effect in Chorus-modus
        } else {
            baseDelayMs = FLANGER_MANUAL_MIN_MS
                    + (manual / 100f) * (FLANGER_MANUAL_MAX_MS - FLANGER_MANUAL_MIN_MS);
            depthMs = (depth / 100f) * FLANGER_DEPTH_FACTOR_MAX * baseDelayMs;
            feedbackCoef = (resonance / 100f) * RESONANCE_MAX_FEEDBACK;
        }

        float delayMs = Math.max(0.1f, baseDelayMs + depthMs * lfoValue);
        float delaySamples = (delayMs / 1000f) * SAMPLE_RATE;

        float delayed = readInterpolated(buffer, writeIndex, delaySamples);
        buffer[writeIndex] = input + feedbackCoef * delayed;

        return 0.5f * input + 0.5f * delayed;
    }

    /**
     * Rate in Hz: de handmatige Rate-knop zolang Tempo Sync uitstaat, anders
     * de snelheid die hoort bij de gekozen nootwaarde op het huidige
     * songtempo (manual: "This is disabled in Tempo Sync, and you cannot
     * make this setting" over de Rate-knop).
     */
    private float computeRateHz() {
        if (tempoSync.isOff()) {
            float maxHz = (mode == CfMode.FLANG) ? RATE_HZ_MAX_FLANGER : RATE_HZ_MAX_CHORUS;
            return RATE_HZ_MIN + (rate / 100f) * (maxHz - RATE_HZ_MIN);
        }
        double beatsPerSecond = bpm / 60.0;
        return (float) (beatsPerSecond / tempoSync.getBeats());
    }

    private void advanceLfo() {
        float increment = (float) (2 * Math.PI * computeRateHz() / SAMPLE_RATE);
        lfoPhase += increment;
        if (lfoPhase > 2 * Math.PI) {
            lfoPhase -= (float) (2 * Math.PI);
        }
    }

    private static float readInterpolated(float[] buffer, int writeIndex, float delaySamples) {
        int length = buffer.length;
        if (!Float.isFinite(delaySamples)) {
            return 0f; // kapotte delaytijd (Infinity/NaN) -> geen delay-signaal
        }
        // Float-modulo i.p.v. een while-lus: bij readPos == -Infinity zou
        // "while (readPos < 0) readPos += length" nooit stoppen en de audio-
        // thread vastlopen.
        float readPos = ((writeIndex - delaySamples) % length + length) % length;

        int i0 = (int) Math.floor(readPos);
        int i1 = (i0 + 1) % length;
        float frac = readPos - i0;

        return buffer[i0] * (1f - frac) + buffer[i1] * frac;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------
    // Getters en setters
    // ---------------------------------------------------------------

    public CfMode getMode() {
        return mode;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder — zie de toelichting bij LfoBlock.setWaveformEnum(...).
     */
    public void setModeEnum(CfMode mode) {
        this.mode = mode;
    }

    /** String-overload voor de SVG-bridge: JS kan geen CfMode-enum aanleveren. */
    public void setMode(String label) {
        setModeEnum(SynthEnums.fromLabel(CfMode.class, label));
    }

    public ModPhase getPhase() {
        return phase;
    }

    /** Zie de toelichting bij setModeEnum(...): geen gelijknamige overload. */
    public void setPhaseEnum(ModPhase phase) {
        this.phase = phase;
    }

    /** String-overload voor de SVG-bridge: JS kan geen ModPhase-enum aanleveren. */
    public void setPhase(String label) {
        setPhaseEnum(SynthEnums.fromLabel(ModPhase.class, label));
    }

    public int getRate() {
        return rate;
    }

    public void setRate(int rate) {
        this.rate = clamp(rate, 0, 100);
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int depth) {
        this.depth = clamp(depth, 0, 100);
    }

    public int getManual() {
        return manual;
    }

    public void setManual(int manual) {
        this.manual = clamp(manual, 0, 100);
    }

    public int getResonance() {
        return resonance;
    }

    public void setResonance(int resonance) {
        this.resonance = clamp(resonance, 0, 100);
    }

    public TempoSyncValue getTempoSync() {
        return tempoSync;
    }

    /** Zie de toelichting bij setModeEnum(...): geen gelijknamige overload. */
    public void setTempoSyncEnum(TempoSyncValue tempoSync) {
        this.tempoSync = (tempoSync != null) ? tempoSync : TempoSyncValue.OFF;
    }

    /** String-overload voor de SVG-bridge: JS kan geen TempoSyncValue-enum aanleveren. */
    public void setTempoSync(String label) {
        setTempoSyncEnum(SynthEnums.fromLabel(TempoSyncValue.class, label));
    }

    public double getBpm() {
        return bpm;
    }

    public void setBpm(double bpm) {
        this.bpm = bpm;
    }
}