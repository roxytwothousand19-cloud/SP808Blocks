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
 * Belangrijk, en makkelijk te missen bij een eerste lezing van de manual:
 * er is maar ÉÉN fysieke waarden-array van 16 stappen ("Value 1-16", zie
 * het voorbeeld op p.154). "StM1" en "StM2" zijn geen twee apart in te
 * voeren reeksen — het zijn twee AFGELEIDE leesvensters op diezelfde 16
 * waarden, met een verschillende offset/wrap afhankelijk van series vs.
 * parallel motion (zie #resolveIndexA()/#resolveIndexB()). Vandaar hier
 * één {@link #values} array plus {@link #setValue}/{@link #getValue};
 * er is bewust geen aparte "StM2-array" (een eerdere versie van dit blok
 * had dat wel, wat bij series motion — EndStep 9-16 — betekende dat een
 * hele reeks ingevoerde StM2-waarden domweg genegeerd werd, wat verwarrend
 * bleek zodra de UI meer dan 8 stappen liet zien).
 *
 * Fase 1 (deze klasse): de kernmechaniek — Trig-gedrag, EndStep met
 * series/parallel motion, 16 stapwaarden, Gate.T-berekening en
 * BPM/nootwaarde-gebaseerde steptiming. Nog NIET gedaan: koppeling met een
 * echte song-klok voor MEAS/SngPLY, en de RST/TIE-notenaam-mapping die
 * alleen relevant is in combinatie met Algorithm 20 "VIRTUAL ANALOG
 * SYNTH" (zie README_StepMod.md voor de volledige routekaart).
 */
public class StepModulatorBlock {

    private static final int STEP_COUNT = 16;
    private static final String[] NOTE_NAMES =
            {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    /**
     * Sentinel-waarden voor "Value1-16" wanneer dit blok gekoppeld is aan
     * een noot-parameter (StM1 &#8594; VcoBlock/SynthCommon notenummer, manual
     * p.157 "Combining with the Virtual Analog Synthesizer"): normale
     * waarden 0..127 zijn dan een MIDI-notenummer, maar {@code REST} en
     * {@code TIE} zijn twee speciale gevallen die de manual expliciet
     * benoemt ("the values are not the numerals 0-127, but change to the
     * names of the sounds RST (Rest), TIE, D-, D#, ..., F#9, G9").
     */
    public static final int REST = -1;
    /** Zie {@link #REST}. "When TIE is selected, the gate in the previous step is held opened." */
    public static final int TIE = -2;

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

    private final int[] values = new int[STEP_COUNT]; // "Value 1-16" (manual p.154), 0..127 per stap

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
     * Huidige "StM1"-waarde (0..127) voor de actieve stap: leest de gedeelde
     * {@link #values}-array op de door #resolveIndexA() bepaalde positie.
     */
    public int getCurrentValueA() {
        return values[resolveIndexA()];
    }

    /**
     * Huidige "StM2"-waarde (0..127): leest dezelfde gedeelde array, op de
     * door #resolveIndexB() bepaalde positie. In series motion valt dat
     * samen met resolveIndexA() — "StM2 -> Same as StM1" (manual p.155) is
     * hier dus geen speciaal geval, maar het vanzelfsprekende gevolg van
     * beide indices op dezelfde array te laten wijzen.
     */
    public int getCurrentValueB() {
        return values[resolveIndexB()];
    }

    public int getCurrentStep() {
        return currentStep;
    }

    /**
     * Series motion (EndStep 9..16): alle stappen 1..EndStep gaan naar
     * zowel StM1 als StM2 ("StM2 -> Same as StM1", manual p.155).
     * Parallel motion (EndStep 1..8): StM1 gebruikt stappen 1..EndStep.
     * Public (niet enkel voor tests): de SVG-bridge gebruikt dit om de
     * StM1/StM2-playhead-indicatoren op de juiste stap te tonen, zonder
     * deze indexrekenkunde in JavaScript te hoeven dupliceren.
     */
    public int resolveIndexA() {
        int cycle = Math.max(1, endStep);
        return currentStep % cycle;
    }

    /**
     * Parallel motion (EndStep 1..8): StM2 gebruikt een eigen blok van
     * EndStep stappen, verschoven met 8 (manual voorbeeld "EndStep = 6":
     * StM2 <- stappen 9..14, repeterend). Series motion (EndStep 9..16):
     * StM2 volgt exact dezelfde index als StM1. Public, zelfde reden als
     * #resolveIndexA().
     */
    public int resolveIndexB() {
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

    /**
     * Stelt de "Value" van één stap in (1-based stapnummer, zoals
     * "Value1-16" in de manual): {@link #REST}, {@link #TIE}, of een
     * MIDI-notenummer 0..127. Dit is de enige plek waar stapwaarden
     * ingevoerd worden — StM1/StM2 lezen hier allebei uit (zie
     * #getCurrentValueA()/#getCurrentValueB()).
     */
    public void setValue(int stepNumberOneBased, int value) {
        values[clampStepIndex(stepNumberOneBased)] = clampValue(value);
    }

    public int getValue(int stepNumberOneBased) {
        return values[clampStepIndex(stepNumberOneBased)];
    }

    /**
     * String-overload voor de SVG-bridge: zet de waarde van één stap via
     * label ("RST", "TIE", of een notenaam zoals "C4"/"D#4" — zie
     * #noteNumberFromLabel(String)).
     */
    public void setNoteValue(int stepNumberOneBased, String label) {
        setValue(stepNumberOneBased, noteNumberFromLabel(label));
    }

    /** Leesbaar label voor de waarde van één stap: "RST", "TIE", of een notenaam ("C4"). */
    public String getNoteLabel(int stepNumberOneBased) {
        return noteLabelFor(getValue(stepNumberOneBased));
    }

    /** Leesbaar label voor de huidige StM1-waarde (zie #getCurrentValueA()). */
    public String getCurrentNoteLabelA() {
        return noteLabelFor(getCurrentValueA());
    }

    /**
     * Zet een MIDI-notenummer (of {@link #REST}/{@link #TIE}) om naar een
     * leesbaar label. Zelfde notenaam-conventie als
     * {@code SynthWebBridge#getNoteNameWithOctave} (C..B, octaaf =
     * noteNumber/12 - 1), maar zonder spatie tussen naam en octaaf zodat
     * het compact past in een stap-cel ("C4" i.p.v. "C 4").
     */
    static String noteLabelFor(int value) {
        if (value == REST) {
            return "RST";
        }
        if (value == TIE) {
            return "TIE";
        }
        int clamped = Math.max(0, Math.min(127, value));
        int octave = (clamped / 12) - 1;
        return NOTE_NAMES[clamped % 12] + octave;
    }

    /**
     * Zet een label ("RST", "TIE", of een notenaam als "C4"/"D#-1") terug
     * om naar de interne int-waarde. Onbekende labels vallen terug op een
     * middenwaarde (60 = C4) in plaats van een exception te gooien — een
     * verkeerd getypt label in de UI mag nooit de audio-thread laten
     * crashen (zelfde filosofie als de clampende setters elders in dit
     * blok).
     */
    static int noteNumberFromLabel(String label) {
        if (label == null) {
            return 60;
        }
        String trimmed = label.trim();
        if (trimmed.equalsIgnoreCase("RST")) {
            return REST;
        }
        if (trimmed.equalsIgnoreCase("TIE")) {
            return TIE;
        }
        // Notenaam + octaaf, bv. "C4", "D#-1", "F#9". De naam is 1 of 2
        // tekens (2 als er een '#' bij hoort), de rest is het octaal-getal.
        int nameLength = (trimmed.length() > 1 && trimmed.charAt(1) == '#') ? 2 : 1;
        if (trimmed.length() <= nameLength) {
            return 60;
        }
        String namePart = trimmed.substring(0, nameLength);
        String octavePart = trimmed.substring(nameLength);
        int noteIndex = -1;
        for (int i = 0; i < NOTE_NAMES.length; i++) {
            if (NOTE_NAMES[i].equalsIgnoreCase(namePart)) {
                noteIndex = i;
                break;
            }
        }
        if (noteIndex == -1) {
            return 60;
        }
        try {
            int octave = Integer.parseInt(octavePart);
            return clampValue((octave + 1) * 12 + noteIndex);
        } catch (NumberFormatException e) {
            return 60;
        }
    }

    private static int clampStepIndex(int stepNumberOneBased) {
        int zeroBased = stepNumberOneBased - 1;
        return Math.max(0, Math.min(STEP_COUNT - 1, zeroBased));
    }

    /**
     * Klemt naar het geldige bereik voor "Value": {@link #TIE} (-2) t/m 127.
     * Ruimer dan het pure MIDI-bereik (0..127) omdat dezelfde array ook de
     * RST/TIE-sentinels moet kunnen bevatten (zie de klasse-javadoc).
     */
    private static int clampValue(int value) {
        return Math.max(TIE, Math.min(127, value));
    }
}
