package pkg808blocks.processing;

import pkg808blocks.processing.SynthEnums.GateTimeMode;
import pkg808blocks.processing.SynthEnums.StepTempoMode;
import pkg808blocks.processing.SynthEnums.TempoSyncValue;
import pkg808blocks.processing.SynthEnums.TrigMode;

/**
 * Virtuele recreatie van de SP-808 Step Modulator (manual hoofdstuk 11,
 * "Utilizing the Step Modulator"). Dit blok genereert GEEN audio-sample
 * zelf — het is een controller-block zoals SynthCommon: het levert per
 * stap twee stuurwaarden (StM1/StM2, elk 0..127) die elders aan een
 * effect-parameter gekoppeld worden (bv. VCF CutoffFreq/Resonance), en
 * een Gate.T-signaal dat "TriggerIn" aan/uit kan sturen.
 *
 * Fase 1 (deze klasse): de kernmechaniek — Trig-gedrag, EndStep met
 * series/parallel motion, 16 stapwaarden per kanaal, Gate.T-berekening en
 * BPM/nootwaarde-gebaseerde steptiming. Nog NIET gedaan: wiring naar
 * SynthPatch/SynthWebBridge/AudioEngine, koppeling met een echte
 * song-klok voor MEAS/SngPLY, en de RST/TIE-notenaam-mapping die alleen
 * relevant is in combinatie met Algorithm 20 "VIRTUAL ANALOG SYNTH" (zie
 * README_StepMod.md voor de volledige routekaart).
 */
public class StepModulatorBlock {

    private static final int STEP_COUNT = 16;

    // ---- Parameters (allemaal volatile: gezet vanaf de FX-thread via de
    // SVG-bridge, gelezen vanaf de audio-thread in tick() — zelfde
    // threading-contract als LfoBlock/DelayBlock). ----

    private volatile TrigMode trig = TrigMode.REPEAT;      // manual default op Effects Patch A99
    private volatile int endStep = 16;                     // 1..16
    private volatile GateTimeMode gateTimeMode = GateTimeMode.LINK;
    private volatile int gateTimePercent = 65;              // 1..100, alleen betekenisvol bij GateTimeMode.PERCENT
    private volatile StepTempoMode stepTempoMode = StepTempoMode.SONG;
    private volatile double bpm = 120.0;                     // alleen betekenisvol bij StepTempoMode.FIXED; 20.0..500.0
    private volatile double songBpm = 120.0;                 // door SynthCommon/song-klok bij te werken zolang SONG actief is
    private volatile TempoSyncValue stepNoteValue = TempoSyncValue.N1_4; // "Step..." nootwaarde
    private volatile double sampleRate = 44100.0;

    private final int[] valuesA = new int[STEP_COUNT]; // "StM1", 0..127 per stap
    private final int[] valuesB = new int[STEP_COUNT]; // "StM2", 0..127 per stap

    // ---- Runtime-state. Zowel door pressStepMod()/stop() (FX-thread) als
    // door tick() (audio-thread) aangeraakt -> volatile, zelfde reden als
    // bij LfoBlock (zie het commentaar daar bij phase/samplesSinceTrigger). ----
    private volatile boolean running = false;
    private volatile int currentStep = 0;      // 0-based, loopt binnen 0..endStep-1
    private volatile long samplesIntoStep = 0;

    /**
     * Simuleert het indrukken van de fysieke [STEP MOD]-knop. Het gedrag
     * hangt af van "Trig" (manual p.154, "Changes in the Performance of the
     * Step Modulator Made with the 'Trig' Setting"):
     *
     * <ul>
     *   <li>1STEP  — direct één stap vooruit, geen doorlopende beweging.</li>
     *   <li>SINGLE — start een enkele doorloop; nogmaals indrukken tijdens
     *       het lopen stopt hem meteen op de huidige stap.</li>
     *   <li>REPEAT — start een herhalende doorloop; nogmaals indrukken
     *       stopt hem meteen op de huidige stap.</li>
     *   <li>MEAS / SngPLY — song-gebonden varianten. Nog niet gekoppeld aan
     *       een songklok (zie README_StepMod.md); gedraagt zich voorlopig
     *       als REPEAT zodat de methode nooit een onbehandeld geval raakt.</li>
     * </ul>
     */
    public void pressStepMod() {
        switch (trig) {
            case ONE_STEP:
                advanceOneStep();
                break;
            case SINGLE:
            case REPEAT:
            case MEAS:
            case SNG_PLY:
            default:
                if (running) {
                    stop();
                } else {
                    running = true;
                    samplesIntoStep = 0;
                }
                break;
        }
    }

    /** Stopt de lopende progressie zonder de huidige stap-positie te wijzigen. */
    public void stop() {
        running = false;
        samplesIntoStep = 0;
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * Eén sample vooruit. Aan te roepen vanuit AudioEngine.run(), net als
     * LfoBlock#generate() — zo blijft de step-klok op de audio-thread
     * lopen zonder een aparte, zelf te bewaken thread te introduceren
     * (zie de "prevent threads from hanging"-les in AudioEngine).
     */
    public void tick() {
        if (!running) {
            return;
        }
        samplesIntoStep++;
        long stepLengthSamples = computeStepLengthSamples();
        if (stepLengthSamples <= 0) {
            return; // ongeldige/nul tempo-instelling: niets doen i.p.v. oneindig snel doorschieten
        }
        if (samplesIntoStep >= stepLengthSamples) {
            samplesIntoStep = 0;
            advanceStepInternal();
        }
    }

    /** Directe, niet-tijdgebonden stap vooruit (gebruikt door 1STEP en door tests). */
    private void advanceOneStep() {
        advanceStepInternal();
    }

    private void advanceStepInternal() {
        int last = Math.max(0, endStep - 1);
        if (currentStep >= last) {
            if (trig == TrigMode.SINGLE) {
                // Eén volledige doorloop voltooid: stop vanzelf op de laatste stap.
                currentStep = last;
                stop();
                return;
            }
            currentStep = 0; // REPEAT/MEAS/SngPLY/1STEP: wrap terug naar het begin
        } else {
            currentStep++;
        }
    }

    /** Lengte van één stap in samples, afgeleid van het effectieve tempo en de gekozen nootwaarde. */
    long computeStepLengthSamples() {
        double effectiveBpm = (stepTempoMode == StepTempoMode.SONG) ? songBpm : bpm;
        if (effectiveBpm <= 0) {
            return 0;
        }
        double beatsPerSecond = effectiveBpm / 60.0;
        double stepsPerSecond = beatsPerSecond / stepNoteValue.getBeats();
        if (stepsPerSecond <= 0) {
            return 0;
        }
        double secondsPerStep = 1.0 / stepsPerSecond;
        return Math.round(secondsPerStep * sampleRate);
    }

    /**
     * True zolang "TriggerIn" open moet staan volgens Gate.T (manual p.155
     * "Control Gate by the 'Gate.T'" en p.158 "About Gate.T (Gate Time)").
     * EXTN: dit blok bemoeit zich niet met TriggerIn (extern beheerd) ->
     * altijd true zodat een externe bron ongehinderd blijft sturen.
     * LINK: open zolang de Step Modulator loopt.
     * PERCENT: per stap open gedurende gateTimePercent% van de stapduur,
     * daarna dicht tot de volgende stap begint (zie het "staccato/tenuto"-
     * diagram in de manual).
     */
    public boolean isGateOpen() {
        if (!running) {
            return gateTimeMode == GateTimeMode.EXTN; // extern beheerd blijft "open"; anders staat de modulator stil = dicht
        }
        switch (gateTimeMode) {
            case EXTN:
                return true;
            case LINK:
                return true;
            case PERCENT:
                long stepLengthSamples = computeStepLengthSamples();
                if (stepLengthSamples <= 0) {
                    return false;
                }
                long onSamples = Math.round(stepLengthSamples * (gateTimePercent / 100.0));
                return samplesIntoStep < onSamples;
            default:
                return true;
        }
    }

    /**
     * Huidige "StM1"-waarde (0..127) voor de actieve stap, rekening houdend
     * met series/parallel motion (zie #resolveIndexA()).
     */
    public int getCurrentValueA() {
        return valuesA[resolveIndexA()];
    }

    /**
     * Huidige "StM2"-waarde (0..127); zie #resolveIndexB(). In series motion
     * leest dit letterlijk uit de StM1-array ("StM2 -> Same as StM1", manual
     * p.155) — niet slechts dezelfde index in een eigen StM2-array.
     */
    public int getCurrentValueB() {
        if (isSeriesMotion()) {
            return valuesA[resolveIndexA()];
        }
        return valuesB[resolveIndexB()];
    }

    public int getCurrentStep() {
        return currentStep;
    }

    /**
     * Series motion (EndStep 9..16): alle stappen 1..EndStep gaan naar
     * zowel StM1 als StM2 ("StM2 -> Same as StM1", manual p.155).
     * Parallel motion (EndStep 1..8): StM1 gebruikt stappen 1..EndStep.
     */
    int resolveIndexA() {
        int cycle = Math.max(1, endStep);
        return currentStep % cycle;
    }

    /**
     * Parallel motion (EndStep 1..8): StM2 gebruikt een eigen blok van
     * EndStep stappen, verschoven met 8 (manual voorbeeld "EndStep = 6":
     * StM2 <- stappen 9..14, repeterend). Series motion (EndStep 9..16):
     * StM2 volgt exact dezelfde index als StM1.
     */
    int resolveIndexB() {
        if (isSeriesMotion()) {
            return resolveIndexA();
        }
        int cycle = Math.max(1, endStep);
        return 8 + (currentStep % cycle);
    }

    /**
     * True = series motion (één doorlopende ketting van tot 16 stappen),
     * false = parallel motion (twee onafhankelijke 8-staps kettingen).
     * De omslag gebeurt automatisch op EndStep 8/9 (manual p.154, "Series
     * Motion and Parallel Motion").
     */
    public boolean isSeriesMotion() {
        return endStep > 8;
    }

    // ---- Getters/setters. Clamping + de String-overload-conventie volgen
    // exact het patroon uit LfoBlock/DelayBlock (zie het commentaar bij
    // LfoBlock#setWaveformEnum voor waarom de enum- en String-setter nooit
    // gelijknamig mogen zijn). ----

    public TrigMode getTrig() {
        return trig;
    }

    public void setTrigEnum(TrigMode trig) {
        this.trig = (trig != null) ? trig : TrigMode.REPEAT;
    }

    /** String-overload voor de SVG-bridge. */
    public void setTrig(String label) {
        setTrigEnum(SynthEnums.fromLabel(TrigMode.class, label));
    }

    public int getEndStep() {
        return endStep;
    }

    public void setEndStep(int endStep) {
        int clamped = Math.max(1, Math.min(STEP_COUNT, endStep));
        this.endStep = clamped;
        if (currentStep >= clamped) {
            currentStep = 0; // een krimpende range mag nooit een stale, buiten-bereik index achterlaten
        }
    }

    public GateTimeMode getGateTimeMode() {
        return gateTimeMode;
    }

    public void setGateTimeModeEnum(GateTimeMode gateTimeMode) {
        this.gateTimeMode = (gateTimeMode != null) ? gateTimeMode : GateTimeMode.LINK;
    }

    /** String-overload voor de SVG-bridge. */
    public void setGateTimeMode(String label) {
        setGateTimeModeEnum(SynthEnums.fromLabel(GateTimeMode.class, label));
    }

    public int getGateTimePercent() {
        return gateTimePercent;
    }

    public void setGateTimePercent(int gateTimePercent) {
        this.gateTimePercent = Math.max(1, Math.min(100, gateTimePercent));
    }

    public StepTempoMode getStepTempoMode() {
        return stepTempoMode;
    }

    public void setStepTempoModeEnum(StepTempoMode stepTempoMode) {
        this.stepTempoMode = (stepTempoMode != null) ? stepTempoMode : StepTempoMode.SONG;
    }

    /** String-overload voor de SVG-bridge. */
    public void setStepTempoMode(String label) {
        setStepTempoModeEnum(SynthEnums.fromLabel(StepTempoMode.class, label));
    }

    public double getBpm() {
        return bpm;
    }

    /** Alleen van toepassing als StepTempoMode.FIXED actief is (manual: 20.0–500.0). */
    public void setBpm(double bpm) {
        this.bpm = Math.max(20.0, Math.min(500.0, bpm));
    }

    /** Door de songklok/SynthCommon bij te werken zolang StepTempoMode.SONG actief is. */
    public void setSongBpm(double songBpm) {
        this.songBpm = songBpm;
    }

    public double getSongBpm() {
        return songBpm;
    }

    public TempoSyncValue getStepNoteValue() {
        return stepNoteValue;
    }

    public void setStepNoteValueEnum(TempoSyncValue stepNoteValue) {
        this.stepNoteValue = (stepNoteValue != null && !stepNoteValue.isOff())
                ? stepNoteValue
                : TempoSyncValue.N1_4;
    }

    /** String-overload voor de SVG-bridge. */
    public void setStepNoteValue(String label) {
        setStepNoteValueEnum(SynthEnums.fromLabel(TempoSyncValue.class, label));
    }

    public double getSampleRate() {
        return sampleRate;
    }

    public void setSampleRate(double sampleRate) {
        this.sampleRate = sampleRate;
    }

    /** Stelt de "StM1"-waarde (0..127) van één stap in (1-based stapnummer, zoals in de manual). */
    public void setValueA(int stepNumberOneBased, int value) {
        valuesA[clampStepIndex(stepNumberOneBased)] = clampValue(value);
    }

    public int getValueA(int stepNumberOneBased) {
        return valuesA[clampStepIndex(stepNumberOneBased)];
    }

    /** Stelt de "StM2"-waarde (0..127) van één stap in (1-based stapnummer, zoals in de manual). */
    public void setValueB(int stepNumberOneBased, int value) {
        valuesB[clampStepIndex(stepNumberOneBased)] = clampValue(value);
    }

    public int getValueB(int stepNumberOneBased) {
        return valuesB[clampStepIndex(stepNumberOneBased)];
    }

    private static int clampStepIndex(int stepNumberOneBased) {
        int zeroBased = stepNumberOneBased - 1;
        return Math.max(0, Math.min(STEP_COUNT - 1, zeroBased));
    }

    private static int clampValue(int value) {
        return Math.max(0, Math.min(127, value));
    }
}
