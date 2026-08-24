package pkg808blocks.processing;

import pkg808blocks.interfaces.SignalProcessor;
import pkg808blocks.processing.SynthEnums.LfoWaveform;

/**
 * Virtuele VCA (Voltage Controlled Amplifier).
 *
 * Reproduceert, virtueel, de VCA zoals beschreven in het MV-8800
 * Effect Block hoofdstuk (paragraaf "VCA (Virtual VCA)", p. A-58/A-59).
 * Het signaal dat van de VCF komt wordt versterkt, en dat versterkte
 * volumeniveau (en de veranderingen daarin) is de output van dit blok.
 *
 * De uiteindelijke gain die per sample wordt toegepast, is opgebouwd uit:
 *  1) Initial Gain    - een statisch basisniveau;
 *  2) Envelope         - een ADSR-hullkromme (Attack/Decay/Sustain/Release),
 *                        geschaald met Envelope Depth;
 *  3) Velo Sens        - hoe hard de noot is aangeslagen (velocity);
 *  4) Ext Lev Follow   - het niveau van een extern audiosignaal;
 *  5) Lfo Depth        - tremolo (periodieke volumemodulatie).
 *
 * Zie README.md voor de wiskundige onderbouwing van elke stap.
 */
public class VcaBlock implements SignalProcessor {

    // ---- Parameters zoals in de handleiding gedefinieerd ------------------

    private volatile int initialGain = 0;        // 0..100
    private volatile int envDepth = 100;         // 0..200

    // Volume Envelope (ADSR)
    private volatile int attack = 0;             // 0..100
    private volatile int decay = 0;              // 0..100
    private volatile int sustain = 100;          // 0..100
    private volatile int release = 0;            // 0..100

    // Modulatie
    private volatile int lfoDepth = 0;           // 0..100 (Tremolo)
    private volatile int extLevFollow = 0;       // 0..100
    private volatile int velocitySens = 0;       // 0..100

    // ---- Interne staat (niet als parameter in de handleiding, maar nodig
    //      om het blok als SignalProcessor per-sample te laten werken) -----

    /** Bereik waarbinnen de 0..100 tijd-parameters worden gemapt (zie README). */
    private static final float MIN_TIME_S = 0.001f;   // 1 ms
    private static final float MAX_TIME_S = 20f;       // 20 s

    private enum Stage { IDLE, ATTACK, DECAY, SUSTAIN, RELEASE }

    private final float sampleRate;
    // stage/envLevel/releaseStartLevel/velocity/externalLevel worden geschreven
    // vanaf de FX-thread (triggerOn/triggerOff/setExternalLevel) en gelezen op
    // elke sample vanaf de audio-thread (process()) -> volatile.
    private volatile Stage stage = Stage.IDLE;
    private volatile float envLevel = 0f;          // huidig niveau van de hullkromme, 0..1
    private volatile float releaseStartLevel = 0f; // envLevel op het moment van Trigger Off

    private volatile int velocity = 100;           // 0..127, laatst ontvangen Note-On velocity
    private volatile float externalLevel = 0f;     // 0..1, laatst doorgegeven extern niveau

    // Eenvoudige interne LFO t.b.v. het tremolo-effect. In het echte
    // apparaat is dit een gedeeld LFO-blok; hier vereenvoudigd tot een
    // lokale oscillator zodat VcaBlock zelfstandig bruikbaar is.
    private volatile LfoWaveform lfoWaveform = LfoWaveform.TRI;
    private volatile float lfoRateHz = 5f;
    private float lfoPhase = 0f;          // 0..1
    private float sampleHoldValue = 0f;   // laatst "gesamplede" waarde voor SH

    public VcaBlock(float sampleRate) {
        this.sampleRate = sampleRate;
    }

    public VcaBlock() {
        this(44100f);
    }

    // ---- Note- en modulatie-events -----------------------------------------

    /**
     * Trigger In "On" (zie fig. A-58): start de volume-envelope bij de
     * Attack-fase. De velocity (0..127) wordt gebruikt door Velo Sens.
     */
    public void triggerOn(int velocity) {
        this.velocity = clamp(velocity, 0, 127);
        this.stage = Stage.ATTACK;
    }

    /**
     * Trigger In "Off": de envelope gaat vanaf het huidige niveau naar de
     * Release-fase, zoals in de handleiding beschreven ("...totdat het
     * volume zijn minimumwaarde bereikt").
     */
    public void triggerOff() {
        if (stage != Stage.IDLE) {
            releaseStartLevel = envLevel;
            stage = Stage.RELEASE;
        }
    }

    /** Voedt het extern ingangsniveau (0..1) t.b.v. Ext Lev Follow. */
    public void setExternalLevel(float level) {
        this.externalLevel = clamp(level, 0f, 1f);
    }

    public boolean isActive() {
        return stage != Stage.IDLE;
    }

    // ---- SignalProcessor ----------------------------------------------------

    @Override
    public float process(float input) {
        advanceEnvelope();
        float lfo = nextLfoValue();     // -1..1
        float gain = computeGain(lfo);
        return input * gain;
    }

    // ---- Kernberekeningen -----------------------------------------------

    /**
     * Combineert alle bijdragen tot één gainfactor. Zie README.md,
     * sectie "Opbouw van de gain", voor de motivatie per term.
     */
    private float computeGain(float lfo) {
        // 1) Initial Gain: basisniveau, 0..100 -> 0..1
        float base = initialGain / 100f;

        // 2) Envelope: envLevel (0..1) geschaald met Envelope Depth (0..200 -> 0..2)
        float envelopeContribution = envLevel * (envDepth / 100f);

        float gain = base + envelopeContribution;

        // 3) Velo Sens: bij 0 geen effect (factor 1), bij 100 volledig
        //    proportioneel aan de velocity (0..1)
        float velocityNorm = velocity / 127f;
        float velocityFactor = 1f + (velocityNorm - 1f) * (velocitySens / 100f);
        gain *= velocityFactor;

        // 4) Ext Lev Follow: extern niveau telt naar rato mee op in de gain
        float extContribution = externalLevel * (extLevFollow / 100f);
        gain += extContribution;

        // 5) Lfo Depth: tremolo, moduleert de gain rond zijn huidige waarde
        float lfoFactor = 1f + lfo * (lfoDepth / 100f);
        gain *= lfoFactor;

        return Math.max(0f, gain);
    }

    /** Doorloopt de ADSR-toestandsmachine met één sample per aanroep. */
    private void advanceEnvelope() {
        switch (stage) {
            case IDLE:
                envLevel = 0f;
                break;

            case ATTACK: {
                float t = mapTime(attack);
                float step = 1f / (t * sampleRate);
                envLevel += step;
                if (envLevel >= 1f) {
                    envLevel = 1f;
                    stage = Stage.DECAY;
                }
                break;
            }

            case DECAY: {
                float t = mapTime(decay);
                float target = sustain / 100f;
                float step = (1f - target) / (t * sampleRate);
                envLevel -= step;
                if (envLevel <= target) {
                    envLevel = target;
                    stage = Stage.SUSTAIN;
                }
                break;
            }

            case SUSTAIN:
                envLevel = sustain / 100f;
                break;

            case RELEASE: {
                float t = mapTime(release);
                float step = releaseStartLevel / (t * sampleRate);
                envLevel -= step;
                if (envLevel <= 0f) {
                    envLevel = 0f;
                    stage = Stage.IDLE;
                }
                break;
            }
        }
    }

    /**
     * Zet een 0..100 tijd-parameter om naar een tijd in seconden via een
     * exponentiële curve tussen MIN_TIME_S en MAX_TIME_S. Zie README.md
     * voor de formule en de reden voor deze keuze.
     */
    private float mapTime(int param0to100) {
        float x = param0to100 / 100f;
        return (float) (MIN_TIME_S * Math.pow(MAX_TIME_S / MIN_TIME_S, x));
    }

    /** Genereert de volgende LFO-sample (-1..1) voor het tremolo-effect. */
    private float nextLfoValue() {
        float value;
        switch (lfoWaveform) {
            case SQR:
                value = (lfoPhase < 0.5f) ? 1f : -1f;
                break;
            case SAW:
                value = 2f * lfoPhase - 1f;
                break;
            case SH:
                value = sampleHoldValue;
                break;
            case TRI:
            default:
                value = (lfoPhase < 0.5f)
                        ? (4f * lfoPhase - 1f)
                        : (3f - 4f * lfoPhase);
                break;
        }

        lfoPhase += lfoRateHz / sampleRate;
        if (lfoPhase >= 1f) {
            lfoPhase -= 1f;
            if (lfoWaveform == LfoWaveform.SH) {
                sampleHoldValue = (float) (Math.random() * 2 - 1);
            }
        }
        return value;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- Getters en setters (met validatie tegen het bereik uit de
    //      handleiding) ------------------------------------------------------

    public int getInitialGain() {
        return initialGain;
    }

    public void setInitialGain(int initialGain) {
        this.initialGain = clamp(initialGain, 0, 100);
    }

    public int getEnvDepth() {
        return envDepth;
    }

    public void setEnvDepth(int envDepth) {
        this.envDepth = clamp(envDepth, 0, 200);
    }

    public int getEnvA() {
        return attack;
    }

    public void setEnvA(int attack) {
        this.attack = clamp(attack, 0, 100);
    }

    public int getEnvD() {
        return decay;
    }

    public void setEnvD(int decay) {
        this.decay = clamp(decay, 0, 100);
    }

    public int getEnvS() {
        return sustain;
    }

    public void setEnvS(int sustain) {
        this.sustain = clamp(sustain, 0, 100);
    }

    public int getEnvR() {
        return release;
    }

    public void setEnvR(int release) {
        this.release = clamp(release, 0, 100);
    }

    public int getLfoDepth() {
        return lfoDepth;
    }

    public void setLfoDepth(int lfoDepth) {
        this.lfoDepth = clamp(lfoDepth, 0, 100);
    }

    public int getExtLevFollow() {
        return extLevFollow;
    }

    public void setExtLevFollow(int extLevFollow) {
        this.extLevFollow = clamp(extLevFollow, 0, 100);
    }

    public int getVeloSens() {
        return velocitySens;
    }

    public void setVeloSens(int velocitySens) {
        this.velocitySens = clamp(velocitySens, 0, 100);
    }

    public LfoWaveform getLfoWaveform() {
        return lfoWaveform;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder — zie de toelichting in LfoBlock.setWaveformEnum(...). Dit
     * veld had zelfs nog helemaal geen bridge-veilige String-setter, wat
     * gegarandeerd tot een stille null-toewijzing leidde zodra de VCA-
     * tremolo-knop werd aangeraakt vanuit de SVG.
     */
    public void setLfoWaveformEnum(LfoWaveform lfoWaveform) {
        this.lfoWaveform = lfoWaveform;
    }

    /** String-overload voor de SVG-bridge: JS kan geen LfoWaveform-enum aanleveren. */
    public void setLfoWaveform(String label) {
        setLfoWaveformEnum(SynthEnums.fromLabel(LfoWaveform.class, label));
    }

    public float getLfoRateHz() {
        return lfoRateHz;
    }

    public void setLfoRateHz(float lfoRateHz) {
        this.lfoRateHz = Math.max(0f, lfoRateHz);
    }
}