package pkg808blocks.processing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LfoBlockTest {

    @Test
    void defaultsUseManualRateAndFullDepth() {
        LfoBlock lfo = new LfoBlock();

        assertEquals(0, lfo.getDelay());
        assertEquals(50, lfo.getRate());
        assertEquals(SynthEnums.LfoWaveform.TRI, lfo.getWaveform());
        assertEquals(SynthEnums.TempoSyncValue.OFF, lfo.getTempoSync());
        assertEquals(100, lfo.getDepth());
        assertEquals(120.0, lfo.getBpm());
        assertEquals(44100.0, lfo.getSampleRate());
    }

    @Test
    void manualRateMapsTheControlRangeToFrequency() {
        LfoBlock lfo = new LfoBlock();

        lfo.setRate(0);
        assertEquals(0.1, lfo.getRateInHz(), 1e-9);

        lfo.setRate(100);
        assertEquals(20.0, lfo.getRateInHz(), 1e-9);
    }

    @Test
    void tempoSyncUsesBpmAndSelectedNoteValue() {
        LfoBlock lfo = new LfoBlock();
        lfo.setBpm(120.0);
        lfo.setTempoSync("1/4");

        assertEquals(-1.0, lfo.getRateInHz(), 1e-9);
        assertEquals(SynthEnums.TempoSyncValue.N1_4, lfo.getTempoSync());

        // Let op: generate() geeft de golfvorm-AMPLITUDE terug (een waarde
        // rond -1..1), niet de frequentie — dat is niet hetzelfde als "2 Hz"
        // toetsen. getSyncedRateInHz() (package-private gemaakt, zie
        // LfoBlock.java) is de eigenlijke frequentieberekening: bij 120 bpm
        // en een kwartnoot (1 beat) is dat 120/60 = 2.0 Hz.
        assertEquals(2.0, lfo.getSyncedRateInHz(), 1e-9);
    }

    @Test
    void waveformLabelsAreCaseInsensitiveAndUnknownLabelsAreRejected() {
        LfoBlock lfo = new LfoBlock();

        lfo.setWaveform("saw");
        assertEquals(SynthEnums.LfoWaveform.SAW, lfo.getWaveform());
        assertThrows(IllegalArgumentException.class, () -> lfo.setWaveform("triangle"));

        lfo.setTempoSync("OFF");
        assertEquals(SynthEnums.TempoSyncValue.OFF, lfo.getTempoSync());
        assertThrows(IllegalArgumentException.class, () -> lfo.setTempoSync("free"));
    }

    @Test
    void settersClampIntegerControlsAndPreserveOtherValues() {
        LfoBlock lfo = new LfoBlock();

        lfo.setDelay(-1);
        lfo.setRate(101);
        lfo.setDepth(-50);

        assertEquals(0, lfo.getDelay());
        assertEquals(100, lfo.getRate());
        assertEquals(0, lfo.getDepth());

        lfo.setBpm(90.0);
        lfo.setSampleRate(1000.0);
        assertEquals(90.0, lfo.getBpm());
        assertEquals(1000.0, lfo.getSampleRate());
    }

    @Test
    void deterministicWaveformsStartAtExpectedValues() {
        // Elke golfvorm krijgt een eigen, verse LfoBlock. generate() hoogt
        // na elke aanroep de fase op (phase += freqHz/sampleRate) — bij
        // hergebruik van dezelfde instantie voor de volgende golfvorm was
        // die dus niet meer bij fase 0, en toetste je niet meer de
        // "eerste sample" van een cyclus. (Dit was ook de oorzaak van de
        // eerdere faal-uitkomst -0.8 verwacht / 0.4 gekregen bij SAW: de
        // fase stond op dat moment door TRI+SQR al op 0.2, niet op 0.)
        assertEquals(-1.0f, firstSampleOf(SynthEnums.LfoWaveform.TRI), 1e-6f);
        assertEquals(1.0f, firstSampleOf(SynthEnums.LfoWaveform.SQR), 1e-6f);
        // SAW bij fase 0: 2*(0 - floor(0.5)) = 0.0 (niet -0.8 — dat getal
        // klopte niet met de formule in LfoBlock.computeWaveformValue()).
        assertEquals(0.0f, firstSampleOf(SynthEnums.LfoWaveform.SAW), 1e-6f);
    }

    private static float firstSampleOf(SynthEnums.LfoWaveform waveform) {
        LfoBlock lfo = new LfoBlock();
        lfo.setRate(0);
        lfo.setSampleRate(1.0);
        lfo.setWaveformEnum(waveform);
        return lfo.generate();
    }

    @Test
    void depthScalesTheGeneratedSignal() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SQR);
        lfo.setDepth(50);

        assertEquals(0.5f, lfo.generate(), 1e-6f);
    }

    /**
     * Was oorspronkelijk één test die zowel de fade/swell-envelope als de
     * S&H-stabiliteit tegelijk toetste — dat ging mis omdat setDelay(100)
     * de envelope nog laat oplopen tussen sample 1 en 2 (0 -> 0.2 bij deze
     * sample rate), waardoor de tweede sample nooit gelijk kon zijn aan de
     * eerste. Nu opgesplitst in twee tests die elk precies één ding
     * isoleren.
     */
    @Test
    void triggerResetsTheSwellEnvelopeToZero() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SH);
        lfo.setDelay(100); // swell/fade-in: envelope begint na trigger() op 0
        lfo.setSampleRate(1.0);
        lfo.setRate(0);

        lfo.trigger();
        float first = lfo.generate();

        // envelope * raw = 0 * raw = 0.0, ongeacht de (willekeurige) S&H-
        // waarde die raw op dat moment heeft.
        assertEquals(0.0f, first, 1e-6f);
    }

    @Test
    void sampleAndHoldValueStaysConstantWithinACycle() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SH);
        lfo.setDelay(0); // geen swell-envelope: die zou de vergelijking hieronder verstoren
        lfo.setSampleRate(1.0);
        lfo.setRate(0);

        lfo.trigger();
        float first = lfo.generate();
        float second = lfo.generate();

        // Fase gaat van 0.0 naar 0.1 tussen deze twee aanroepen (freqHz=0.1,
        // sampleRate=1.0) — nog geen volledige cyclus (>=1.0), dus de S&H-
        // waarde (shHoldValue) is nog niet herzien en moet gelijk blijven.
        assertEquals(first, second, 1e-6f);
    }
}
