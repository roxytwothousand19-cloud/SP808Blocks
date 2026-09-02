package pkg808blocks.processing;

import pkg808blocks.processing.SynthEnums.DelayMode;
import pkg808blocks.processing.SynthEnums.TempoSyncValue;
import pkg808blocks.interfaces.SignalProcessor;

/**
 * Digitale delay met MONO- en ALT-modus, gebaseerd op een circulaire ringbuffer
 * met lineaire interpolatie voor niet-gehele sample-vertragingen.
 *
 * MONO : één ingang, één uitgang, delaytijd 1-2400 ms.
 * ALT  : één ingang, alternerende (ping-pong) uitgang, delaytijd 1-1200 ms.
 *        Omdat {@link SignalProcessor#process(float)} slechts één mono-sample
 *        per aanroep verwerkt (geen apart L/R-paar), wordt ALT hier
 *        gesimuleerd door de inkomende sample-stroom te interleaven over twee
 *        buffers. Elke buffer ontvangt daardoor maar de helft van de samples,
 *        wat wiskundig gecompenseerd wordt door voor die buffer met een halve
 *        sample rate te rekenen (zie README, sectie "ALT-modus").
 */
public class DelayBlock implements SignalProcessor {

    private static final int SAMPLE_RATE = 44100;          // Hz
    private static final int MAX_MONO_MS = 2400;            // manual A-59
    private static final int MAX_ALT_MS = 1200;              // manual A-59

    // Buffergrootte = maximale delay in samples (+1 marge voor interpolatie)
    private static final int MONO_BUFFER_SIZE = (SAMPLE_RATE * MAX_MONO_MS) / 1000 + 2;
    private static final int ALT_BUFFER_SIZE = (SAMPLE_RATE / 2 * MAX_ALT_MS) / 1000 + 2;

    private final float[] bufferMono = new float[MONO_BUFFER_SIZE];
    private int writeIndexMono = 0;

    private final float[] bufferAlt1 = new float[ALT_BUFFER_SIZE];
    private final float[] bufferAlt2 = new float[ALT_BUFFER_SIZE];
    private int writeIndexAlt1 = 0;
    private int writeIndexAlt2 = 0;
    private boolean altToggle = false;

    private volatile DelayMode mode = DelayMode.MONO;
    private volatile int timeMs = 100;      // 1..2400 (MONO), 1..1200 (ALT) - alleen relevant als tempoSync == OFF
    private volatile int feedback = 0;      // 0..100 %
    private volatile TempoSyncValue tempoSync = TempoSyncValue.OFF;
    private volatile double bpm = 120.0;    // songtempo waarop gesynchroniseerd wordt zolang tempoSync niet OFF is
    private volatile int fxLevel = 50;      // 0..100 %  (nat signaal)
    private volatile int dryLevel = 100;    // 0..100 %  (droog signaal)

    @Override
    public float process(float input) {
        float delayed;
        float effectiveTimeMs = computeEffectiveTimeMs();

        if (mode == DelayMode.MONO) {
            float delaySamples = msToSamples(clamp(effectiveTimeMs, 1f, MAX_MONO_MS), SAMPLE_RATE);
            delayed = readInterpolated(bufferMono, writeIndexMono, delaySamples);

            bufferMono[writeIndexMono] = input + (feedback / 100f) * delayed;
            writeIndexMono = (writeIndexMono + 1) % bufferMono.length;

        } else { // ALT
            float effectiveRate = SAMPLE_RATE / 2f;
            float delaySamples = msToSamples(clamp(effectiveTimeMs, 1f, MAX_ALT_MS), effectiveRate);

            if (altToggle) {
                delayed = readInterpolated(bufferAlt2, writeIndexAlt2, delaySamples);
                bufferAlt2[writeIndexAlt2] = input + (feedback / 100f) * delayed;
                writeIndexAlt2 = (writeIndexAlt2 + 1) % bufferAlt2.length;
            } else {
                delayed = readInterpolated(bufferAlt1, writeIndexAlt1, delaySamples);
                bufferAlt1[writeIndexAlt1] = input + (feedback / 100f) * delayed;
                writeIndexAlt1 = (writeIndexAlt1 + 1) % bufferAlt1.length;
            }
            altToggle = !altToggle;
        }

        return (dryLevel / 100f) * input + (fxLevel / 100f) * delayed;
    }

    // ---------------------------------------------------------------
    // Interne DSP-hulpfuncties
    // ---------------------------------------------------------------

    private static float msToSamples(float ms, float sampleRate) {
        return (ms / 1000f) * sampleRate;
    }

    /**
     * Levert de daadwerkelijk te gebruiken delaytijd in ms: de handmatig
     * ingestelde Time-waarde zolang Tempo Sync uitstaat, anders de tijd die
     * hoort bij de gekozen nootwaarde op het huidige songtempo (manual:
     * "This setting is not effective during Tempo Sync").
     */
    private float computeEffectiveTimeMs() {
        if (tempoSync.isOff()) {
            return timeMs;
        }
        double beatsPerSecond = bpm / 60.0;
        double seconds = tempoSync.getBeats() / beatsPerSecond;
        return (float) (seconds * 1000.0);
    }

    /**
     * Leest de buffer terug op een fractionele positie (writeIndex - delaySamples)
     * en interpoleert lineair tussen de twee omliggende sample-posities.
     */
    private static float readInterpolated(float[] buffer, int writeIndex, float delaySamples) {
        int length = buffer.length;
        if (!Float.isFinite(delaySamples)) {
            return 0f; // kapotte delaytijd (Infinity/NaN) -> geen delay-signaal
        }
        // Float-modulo i.p.v. een while-lus: bij een grote of licht negatieve
        // readPos deed "while (readPos < 0) readPos += length" het werk, maar
        // bij readPos == -Infinity zou die lus nooit stoppen en de audio-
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

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------
    // Getters en setters
    // ---------------------------------------------------------------

    public DelayMode getMode() {
        return mode;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder — zie de toelichting bij LfoBlock.setWaveformEnum(...).
     */
    public void setModeEnum(DelayMode mode) {
        this.mode = mode;
    }

    /** String-overload voor de SVG-bridge: JS kan geen DelayMode-enum aanleveren. */
    public void setMode(String label) {
        setModeEnum(SynthEnums.fromLabel(DelayMode.class, label));
    }

    public int getDelayTime() {
        return timeMs;
    }

    public void setDelayTime(int timeMs) {
        this.timeMs = clamp(timeMs, 1, MAX_MONO_MS);
    }

    public int getFeedbackLevel() {
        return feedback;
    }

    public void setFeedbackLevel(int feedback) {
        this.feedback = clamp(feedback, 0, 100);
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

    public int getEffectLevel() {
        return fxLevel;
    }

    public void setEffectLevel(int fxLevel) {
        this.fxLevel = clamp(fxLevel, 0, 100);
    }

    public int getDirectLevel() {
        return dryLevel;
    }

    public void setDirectLevel(int dryLevel) {
        this.dryLevel = clamp(dryLevel, 0, 100);
    }
}