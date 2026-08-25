package pkg808blocks.processing;

import java.util.Random;
import pkg808blocks.interfaces.SignalGenerator;
import pkg808blocks.processing.SynthEnums.LfoWaveform;
import pkg808blocks.processing.SynthEnums.TempoSyncValue;

import static pkg808blocks.processing.SynthEnums.LfoWaveform;
import static pkg808blocks.processing.SynthEnums.TempoSyncValue;

public class LfoBlock implements SignalGenerator {

    private volatile int fadeTime = 0;       // Delay: 0..100 (tijd tot volledige swell-diepte)
    private volatile int rate = 50;          // 0..100
    private volatile LfoWaveform waveform = LfoWaveform.TRI;
    private volatile TempoSyncValue tempoSync = TempoSyncValue.OFF;

    // Depth-parameters (0..100), zoals OSC1/OSC2, VCF, VCA in de manual.
    // Hier houden we één generieke depth aan; de aanroepende code kan deze
    // waarde per bestemming (OSC/VCF/VCA) verder schalen.
    private volatile int depth = 100;

    // Songtempo waarop gesynchroniseerd wordt zolang tempoSync niet OFF is.
    private volatile double bpm = 120.0;

    // Interne runtime-state. phase/previousPhase/samplesSinceTrigger/triggered/
    // shHoldValue worden zowel door trigger() (FX-thread, via SynthCommon bij
    // Trigger In) als door generate() (audio-thread) aangeraakt -> volatile.
    private volatile double sampleRate = 44100.0;
    private volatile double phase = 0.0;         // 0.0 .. 1.0
    private volatile long samplesSinceTrigger = 0;
    private volatile boolean triggered = false;

    private volatile double shHoldValue = 0.0;
    private volatile double previousPhase = 0.0;
    private final Random random = new Random();

    // Berekent de werkelijke frequentie in Hz op basis van de rate (0.1 Hz tot 20 Hz)
    public double getRateInHz() {
        if (!tempoSync.isOff()) return -1.0; // In sync-modus bepaalt het tempo de snelheid
        return 0.1 + (rate / 100.0) * (20.0 - 0.1);
    }

    // Berekent de frequentie in Hz wanneer Tempo Sync actief is,
    // op basis van bpm en de gekozen nootwaarde (in kwartnoot-beats).
    // Package-private (geen "private") i.p.v. public: alleen zo kan
    // LfoBlockTest 'm rechtstreeks toetsen zonder de publieke API te
    // vervuilen — zelfde truc als bij VcoBlock.computeFrequency(), zie
    // de uitleg in VcoBlockTest.java.
    double getSyncedRateInHz() {
        double beatsPerSecond = bpm / 60.0;
        return beatsPerSecond / tempoSync.getBeats();
    }

    /**
     * Reset de fase en de delay/swell-teller. Aan te roepen op het moment
     * dat "Trigger In" naar On gaat, zoals beschreven bij de Delay-parameter.
     */
    public void trigger() {
        phase = 0.0;
        previousPhase = 0.0;
        samplesSinceTrigger = 0;
        triggered = true;
        shHoldValue = (random.nextDouble() * 2.0) - 1.0;
    }

    @Override
    public float generate() {
        double freqHz = tempoSync.isOff() ? getRateInHz() : getSyncedRateInHz();

        // Golfvorm berekenen op basis van huidige fase (0..1)
        double raw = computeWaveformValue(phase);

        // Fase ophogen voor de volgende sample
        previousPhase = phase;
        phase += freqHz / sampleRate;
        if (phase >= 1.0) {
            phase -= 1.0;
            if (waveform == LfoWaveform.SH) {
                shHoldValue = (random.nextDouble() * 2.0) - 1.0;
            }
        }

        // Delay/swell-envelope toepassen: geleidelijke opbouw naar volledige diepte
        double envelope = computeSwellEnvelope();

        double depthScale = depth / 100.0;

        if (triggered) {
            samplesSinceTrigger++;
        }

        return (float) (raw * envelope * depthScale);
    }

    private double computeWaveformValue(double p) {
        switch (waveform) {
            case TRI:
                // Driehoekgolf: loopt van -1 naar 1 en terug
                return 4.0 * Math.abs(p - Math.floor(p + 0.5)) - 1.0;
            case SQR:
                // Blokgolf: -1 of 1
                return (p < 0.5) ? 1.0 : -1.0;
            case SAW:
                // Zaagtandgolf: van -1 naar 1
                return 2.0 * (p - Math.floor(p + 0.5));
            case SH:
                // Sample and Hold: willekeurige waarde, vastgehouden per cyclus
                return shHoldValue;
            default:
                return 0.0;
        }
    }

    private double computeSwellEnvelope() {
        if (fadeTime <= 0) {
            return 1.0;
        }
        // Delay-waarde 0..100 mappen naar een swell-tijd in seconden.
        // 100 => enkele seconden opbouwtijd, conform "gradually deepening the swelling".
        double swellSeconds = (fadeTime / 100.0) * 5.0;
        double swellSamples = swellSeconds * sampleRate;
        if (swellSamples <= 0) {
            return 1.0;
        }
        double t = samplesSinceTrigger / swellSamples;
        return Math.min(1.0, t);
    }

    // Getters en Setters...

    public int getDelay() {
        return fadeTime;
    }

    public void setDelay(int fadeTime) {
        this.fadeTime = clamp(fadeTime);
    }

    public int getRate() {
        return rate;
    }

    public void setRate(int rate) {
        this.rate = clamp(rate);
    }

    public LfoWaveform getWaveform() {
        return waveform;
    }

    /**
     * Let op: bewust GEEN overload met dezelfde naam als de String-versie
     * hieronder. JavaFX's Java<->JS-brug kiest bij twee gelijknamige setters
     * niet betrouwbaar de juiste overload — hij kan de enum-versie pakken en
     * de JS-string zelf (case-sensitief, op constante-naam i.p.v. label)
     * proberen te converteren, wat stilletjes op `null` uitkomt in plaats
     * van een exception. Vandaar de aparte naam "...Enum".
     */
    public void setWaveformEnum(LfoWaveform waveform) {
        this.waveform = waveform;
    }

    /** String-overload voor de SVG-bridge: JS kan geen LfoWaveform-enum aanleveren. */
    public void setWaveform(String label) {
        setWaveformEnum(SynthEnums.fromLabel(LfoWaveform.class, label));
    }

    public TempoSyncValue getTempoSync() {
        return tempoSync;
    }

    /** Zie de toelichting bij setWaveformEnum(...): geen gelijknamige overload. */
    public void setTempoSyncEnum(TempoSyncValue tempoSync) {
        this.tempoSync = (tempoSync != null) ? tempoSync : TempoSyncValue.OFF;
    }

    /** String-overload voor de SVG-bridge: JS kan geen TempoSyncValue-enum aanleveren. */
    public void setTempoSync(String label) {
        setTempoSyncEnum(SynthEnums.fromLabel(TempoSyncValue.class, label));
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int depth) {
        this.depth = clamp(depth);
    }

    public double getBpm() {
        return bpm;
    }

    public void setBpm(double bpm) {
        this.bpm = bpm;
    }

    public double getSampleRate() {
        return sampleRate;
    }

    public void setSampleRate(double sampleRate) {
        this.sampleRate = sampleRate;
    }

    private int clamp(int value) {
        return Math.max(0, Math.min(100, value));
    }
}