package pkg808blocks.processing;

import pkg808blocks.interfaces.SignalProcessor;
import pkg808blocks.processing.SynthEnums.FilterSlope;
import pkg808blocks.processing.SynthEnums.FilterType;
import pkg808blocks.processing.SynthEnums.LfoWaveform;

/**
 * Virtuele VCF (Voltage Controlled Filter).
 *
 * Reproduceert, virtueel, de VCF zoals beschreven in het MV-8800
 * Effect Block hoofdstuk (paragraaf "VCF (Virtual VCF)", p. A-57/A-58).
 * De geluiden van de VCO's, ruis, een extern signaal en de ringmodulator
 * worden gemengd (Mixer) en vervolgens gefilterd, waarbij de cutoff-
 * frequentie over de tijd kan bewegen onder invloed van een envelope,
 * een LFO, key follow, velocity en het niveau van een extern signaal.
 *
 * Zie README.md voor de wiskundige onderbouwing (o.a. het state-variable
 * filter en alle mapping-formules).
 */
public class VcfBlock implements SignalProcessor {

    // ---- Input Mixer Levels (0..100) ---------------------------------------
    private volatile int osc1Level = 100;
    private volatile int osc2Level = 0;
    private volatile int noiseLevel = 0;
    private volatile int extInLevel = 0;
    private volatile int ringModLevel = 0;

    // ---- Filter eigenschappen -----------------------------------------------
    private volatile FilterType filterType = FilterType.LPF;
    private volatile FilterSlope slope = FilterSlope.SLOPE_24DB;
    private volatile int cutoffFreq = 50;        // 0..100
    private volatile int resonance = 0;          // 0..100

    // ---- Filter Envelope (ADSR) & Modulatie ---------------------------------
    private volatile int envDepth = 0;           // -100..+100 (negatief = geinverteerde envelope)
    private volatile int attack = 0;             // 0..100
    private volatile int decay = 0;              // 0..100
    private volatile int sustain = 100;          // 0..100
    private volatile int release = 0;            // 0..100
    private volatile int lfoDepth = 0;           // 0..100
    private volatile int extLevFollow = 0;       // -100..+100
    private volatile boolean cutoffKeyFollow = true;
    private volatile int velocitySens = 0;       // 0..100

    // ---- Interne (niet in de handleiding gespecificeerde) hulpstaat -------

    private static final float MIN_TIME_S = 0.001f;     // 1 ms
    private static final float MAX_TIME_S = 20f;         // 20 s

    private static final float MIN_CUTOFF_HZ = 20f;      // ondergrens hoorbaar bereik
    private static final float MIN_Q = 0.55f;             // ~geen resonantie
    private static final float MAX_Q = 20f;               // sterke, maar nog stabiele resonantie

    /** Referentienoot voor Cutoff Key Follow (MIDI-notenummer 60 = C4). */
    private static final int KEY_FOLLOW_REFERENCE_NOTE = 60;

    private enum Stage { IDLE, ATTACK, DECAY, SUSTAIN, RELEASE }

    private final float sampleRate;
    // stage/envLevel/releaseStartLevel/velocity/noteNumber/externalLevel worden
    // geschreven vanaf de FX-thread (triggerOn/triggerOff/setExternalLevel) en
    // gelezen op elke sample vanaf de audio-thread (process()) -> volatile.
    private volatile Stage stage = Stage.IDLE;
    private volatile float envLevel = 0f;          // 0..1
    private volatile float releaseStartLevel = 0f;

    private volatile int velocity = 100;           // 0..127
    private volatile int noteNumber = KEY_FOLLOW_REFERENCE_NOTE; // MIDI-notenummer, t.b.v. key follow
    private volatile float externalLevel = 0f;     // 0..1, gevoed via setExternalLevel()

    // Mixer-samples: de vier bronnen die NIET via de process()-parameter
    // binnenkomen (zie README, sectie "De mixer en de process()-parameter").
    private float osc1Sample = 0f;
    private float osc2Sample = 0f;
    private float noiseSample = 0f;
    private float ringModSample = 0f;

    // Eenvoudige interne LFO (zie VcaBlock voor dezelfde aanpak).
    private volatile LfoWaveform lfoWaveform = LfoWaveform.TRI;
    private volatile float lfoRateHz = 5f;
    private float lfoPhase = 0f;
    private float sampleHoldValue = 0f;

    // State-variable-filter toestand: twee cascadeerbare trappen, elk
    // 2-polig (-12 dB/octaaf). Voor -24 dB/octaaf worden beide gebruikt.
    private float stage1Low = 0f;
    private float stage1Band = 0f;
    private float stage2Low = 0f;
    private float stage2Band = 0f;

    public VcfBlock(float sampleRate) {
        this.sampleRate = sampleRate;
    }

    public VcfBlock() {
        this(44100f);
    }

    // ---- Note- en modulatie-events -------------------------------------------

    /** Trigger In "On": start de filter-envelope en legt velocity/noot vast. */
    public void triggerOn(int velocity, int noteNumber) {
        this.velocity = clamp(velocity, 0, 127);
        this.noteNumber = noteNumber;
        this.stage = Stage.ATTACK;
    }

    /** Trigger In "Off": start de release-fase vanaf het huidige envelopeniveau. */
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

    /** Zet de sample van OSC1, zoals die de Mixer van de VCF ingaat. */
    public void setOsc1Sample(float sample) {
        this.osc1Sample = sample;
    }

    /** Zet de sample van OSC2, zoals die de Mixer van de VCF ingaat. */
    public void setOsc2Sample(float sample) {
        this.osc2Sample = sample;
    }

    /** Zet de ruis-sample, zoals die de Mixer van de VCF ingaat. */
    public void setNoiseSample(float sample) {
        this.noiseSample = sample;
    }

    /** Zet de ringmodulator-sample, zoals die de Mixer van de VCF ingaat. */
    public void setRingModSample(float sample) {
        this.ringModSample = sample;
    }

    public boolean isActive() {
        return stage != Stage.IDLE;
    }

    // ---- SignalProcessor --------------------------------------------------

    /**
     * {@code input} representeert het "ExtIn"-kanaal van de Mixer (zie
     * README voor de motivatie). De overige mixerbronnen (OSC1, OSC2,
     * Noise, Ring M) worden vooraf via de bijbehorende setters aangeleverd.
     */
    @Override
    public float process(float input) {
        advanceEnvelope();
        float lfo = nextLfoValue();

        float mixed = mixInputs(input);
        float cutoffHz = computeCutoffHz(lfo);
        float q = mapResonance(resonance);

        return applyFilter(mixed, cutoffHz, q);
    }

    // ---- Mixer --------------------------------------------------------------

    /**
     * Mengt de vijf ingangsbronnen volgens hun niveau (0..100 -> 0..1),
     * exact zoals de handleiding het beschrijft: "Sets the input level to
     * the VCF from each of the sound generators."
     */
    private float mixInputs(float extInSample) {
        return osc1Sample * (osc1Level / 100f)
                + osc2Sample * (osc2Level / 100f)
                + noiseSample * (noiseLevel / 100f)
                + extInSample * (extInLevel / 100f)
                + ringModSample * (ringModLevel / 100f);
    }

    // ---- Cutoff-berekening ----------------------------------------------

    /**
     * Bepaalt de daadwerkelijke cutofffrequentie in Hz, opgebouwd uit de
     * basiswaarde plus alle modulatiebronnen. Zie README.md, sectie
     * "Opbouw van de cutofffrequentie", voor de onderbouwing per term.
     */
    private float computeCutoffHz(float lfo) {
        // 1) Basis cutoff: 0..100 -> 0..1 (genormaliseerd)
        float cutoffNorm = cutoffFreq / 100f;

        // 2) Envelope: bipolaire depth (-100..100 -> -1..1). Een negatieve
        //    depth keert de envelopevorm automatisch om, doordat envLevel
        //    (altijd >= 0) met een negatief getal wordt vermenigvuldigd.
        cutoffNorm += envLevel * (envDepth / 100f);

        // 3) Velo Sens: hogere velocity -> hogere cutoff, naar rato van de
        //    gevoeligheid (zelfde interpolatie-truc als bij VcaBlock).
        float velocityNorm = velocity / 127f;
        cutoffNorm += velocityNorm * (velocitySens / 100f);

        // 4) Cutoff Key Follow: cutoff schuift mee met de toonhoogte,
        //    zodat hogere noten relatief even helder blijven.
        if (cutoffKeyFollow) {
            float octavesFromReference = (noteNumber - KEY_FOLLOW_REFERENCE_NOTE) / 12f;
            // 1 octaaf verschil in noot => 1 octaaf verschuiving in cutoff,
            // uitgedrukt als fractie van het totale (logaritmische) bereik.
            float totalOctaves = (float) (Math.log(MAX_CUTOFF_HZ() / MIN_CUTOFF_HZ) / Math.log(2));
            cutoffNorm += octavesFromReference / totalOctaves;
        }

        // 5) Ext Lev Follow: bipolair, dus kan de cutoff zowel verhogen
        //    als verlagen.
        cutoffNorm += externalLevel * (extLevFollow / 100f);

        // 6) Lfo Depth: vibrato-achtige modulatie van de cutoff.
        cutoffNorm += lfo * (lfoDepth / 100f);

        cutoffNorm = clamp(cutoffNorm, 0f, 1f);

        return MIN_CUTOFF_HZ * (float) Math.pow(MAX_CUTOFF_HZ() / MIN_CUTOFF_HZ, cutoffNorm);
    }

    /**
     * Hoogste bruikbare cutoff. Het state-variable filter hieronder
     * (Chamberlin) is maar voorwaardelijk stabiel: het loopt weg zodra de
     * genormaliseerde coëfficiënt f = 2·sin(π·fc/fs) te dicht bij 2 komt. In
     * de praktijk is fs/6 een veilige, ruime bovengrens; daarboven kan een
     * hoge resonance of een snel bewegende envelope het filter laten
     * exploderen (Infinity -> NaN). We houden ook nog 20 kHz als absolute cap.
     */
    private float MAX_CUTOFF_HZ() {
        return Math.min(20000f, sampleRate / 6f);
    }

    private float mapResonance(int resonance0to100) {
        float x = resonance0to100 / 100f;
        return MIN_Q * (float) Math.pow(MAX_Q / MIN_Q, x);
    }

    // ---- Envelope (identieke opbouw als VcaBlock, maar stuurt de cutoff) --

    private void advanceEnvelope() {
        switch (stage) {
            case IDLE:
                envLevel = 0f;
                break;

            case ATTACK: {
                float t = mapTime(attack);
                envLevel += 1f / (t * sampleRate);
                if (envLevel >= 1f) {
                    envLevel = 1f;
                    stage = Stage.DECAY;
                }
                break;
            }

            case DECAY: {
                float t = mapTime(decay);
                float target = sustain / 100f;
                envLevel -= (1f - target) / (t * sampleRate);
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
                envLevel -= releaseStartLevel / (t * sampleRate);
                if (envLevel <= 0f) {
                    envLevel = 0f;
                    stage = Stage.IDLE;
                }
                break;
            }
        }
    }

    private float mapTime(int param0to100) {
        float x = param0to100 / 100f;
        return MIN_TIME_S * (float) Math.pow(MAX_TIME_S / MIN_TIME_S, x);
    }

    // ---- LFO (identiek aan VcaBlock) ---------------------------------------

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

    // ---- Het filter zelf: een state-variable filter (Chamberlin) --------

    /**
     * Past het filter toe op {@code input} met gegeven cutoff (Hz) en
     * resonantie (Q). Gebruikt een 2-polig (-12 dB/octaaf) state-variable
     * filter; bij {@code SLOPE_24DB} wordt een tweede, identieke trap in
     * serie geschakeld voor -24 dB/octaaf. Zie README.md voor de afleiding
     * van de coëfficiënten.
     */
    private float applyFilter(float input, float cutoffHz, float q) {
        // f is de genormaliseerde cutoff-coëfficiënt van het SVF-algoritme.
        // Voor stabiliteit moet cutoffHz ruim onder de Nyquist-frequentie
        // blijven; dat is al geborgd door MAX_CUTOFF_HZ().
        float f = 2f * (float) Math.sin(Math.PI * cutoffHz / sampleRate);
        float qInv = 1f / q;

        // Stabiliteitsrem: het Chamberlin-SVF divergeert zodra f de grens
        // (2 - qInv) nadert. We blijven daar met een marge onder, zodat ook
        // bij lage Q (grote qInv) en een hoge cutoff het filter niet wegloopt.
        float fMax = Math.max(0.05f, Math.min(1f, 2f - qInv - 0.05f));
        f = Math.max(0f, Math.min(f, fMax));

        float stage1Out = runStage(input, f, qInv, true);

        if (slope == FilterSlope.SLOPE_24DB) {
            return runStage(stage1Out, f, qInv, false);
        }
        return stage1Out;
    }

    /**
     * Eén trap van het state-variable filter. {@code firstStage} bepaalt
     * welk toestandsparenpaar (stage1/stage2) wordt gebruikt en bijgewerkt.
     */
    private float runStage(float input, float f, float qInv, boolean firstStage) {
        float low = firstStage ? stage1Low : stage2Low;
        float band = firstStage ? stage1Band : stage2Band;

        low = low + f * band;
        float high = input - low - qInv * band;
        band = band + f * high;
        float notch = high + low;

        // Vangnet: mocht de filterstaat ondanks de stabiliteitsrem toch ooit
        // weglopen (bv. door een extreme parameter vanuit de bridge), reset
        // dan die trap i.p.v. de Infinity/NaN door de hele keten te laten
        // stromen — daar loopt o.a. de delay-buffer op vast.
        if (!Float.isFinite(low) || !Float.isFinite(band)) {
            low = 0f;
            band = 0f;
            high = 0f;
            notch = 0f;
        }

        if (firstStage) {
            stage1Low = low;
            stage1Band = band;
        } else {
            stage2Low = low;
            stage2Band = band;
        }

        switch (filterType) {
            case BPF:
                return band;
            case HPF:
                return high;
            case NOTCH:
                return notch;
            case LPF:
            default:
                return low;
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- Getters en setters (met validatie tegen het bereik uit de
    //      handleiding) ------------------------------------------------------

    public int getMixOsc1() {
        return osc1Level;
    }

    public void setMixOsc1(int osc1Level) {
        this.osc1Level = clamp(osc1Level, 0, 100);
    }

    public int getMixOsc2() {
        return osc2Level;
    }

    public void setMixOsc2(int osc2Level) {
        this.osc2Level = clamp(osc2Level, 0, 100);
    }

    public int getMixNoise() {
        return noiseLevel;
    }

    public void setMixNoise(int noiseLevel) {
        this.noiseLevel = clamp(noiseLevel, 0, 100);
    }

    public int getMixExtIn() {
        return extInLevel;
    }

    public void setMixExtIn(int extInLevel) {
        this.extInLevel = clamp(extInLevel, 0, 100);
    }

    public int getMixRingM() {
        return ringModLevel;
    }

    public void setMixRingM(int ringModLevel) {
        this.ringModLevel = clamp(ringModLevel, 0, 100);
    }

    public FilterType getFilterType() {
        return filterType;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder — zie de toelichting in LfoBlock.setWaveformEnum(...).
     */
    public void setFilterTypeEnum(FilterType filterType) {
        this.filterType = filterType;
    }

    /** String-overload voor de SVG-bridge: JS kan geen FilterType-enum aanleveren. */
    public void setFilterType(String label) {
        setFilterTypeEnum(SynthEnums.fromLabel(FilterType.class, label));
    }

    public FilterSlope getFilterCurve() {
        return slope;
    }

    /** Zie de toelichting bij setFilterTypeEnum(...): geen gelijknamige overload. */
    public void setFilterCurveEnum(FilterSlope slope) {
        this.slope = slope;
    }

    /** String-overload voor de SVG-bridge: JS kan geen FilterSlope-enum aanleveren. */
    public void setFilterCurve(String label) {
        setFilterCurveEnum(SynthEnums.fromLabel(FilterSlope.class, label));
    }

    public int getCutoff() {
        return cutoffFreq;
    }

    public void setCutoff(int cutoffFreq) {
        this.cutoffFreq = clamp(cutoffFreq, 0, 100);
    }

    public int getResonance() {
        return resonance;
    }

    public void setResonance(int resonance) {
        this.resonance = clamp(resonance, 0, 100);
    }

    public int getEnvDepth() {
        return envDepth;
    }

    public void setEnvDepth(int envDepth) {
        this.envDepth = clamp(envDepth, -100, 100);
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
        this.extLevFollow = clamp(extLevFollow, -100, 100);
    }

    public boolean isCutoffKf() {
        return cutoffKeyFollow;
    }

    public void setCutoffKf(boolean cutoffKeyFollow) {
        this.cutoffKeyFollow = cutoffKeyFollow;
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
     * hieronder — zie de toelichting bij setFilterTypeEnum(...). Dit veld
     * had zelfs nog helemaal geen bridge-veilige String-setter, wat
     * gegarandeerd tot een stille null-toewijzing leidde zodra de VCF-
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