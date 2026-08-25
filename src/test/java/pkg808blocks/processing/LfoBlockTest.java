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
        assertEquals(2.0, lfo.generate(), 2.0);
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
        LfoBlock lfo = new LfoBlock();
        lfo.setRate(0);
        lfo.setSampleRate(1.0);

        lfo.setWaveformEnum(SynthEnums.LfoWaveform.TRI);
        assertEquals(-1.0f, lfo.generate(), 1e-6f);

        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SQR);
        assertEquals(1.0f, lfo.generate(), 1e-6f);

        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SAW);
        assertEquals(-0.8f, lfo.generate(), 1e-6f);
    }

    @Test
    void depthScalesTheGeneratedSignal() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SQR);
        lfo.setDepth(50);

        assertEquals(0.5f, lfo.generate(), 1e-6f);
    }

    @Test
    void triggerResetsFadeAndSampleAndHoldProducesAStableCycleValue() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveformEnum(SynthEnums.LfoWaveform.SH);
        lfo.setDelay(100);
        lfo.setSampleRate(1.0);
        lfo.setRate(0);

        lfo.trigger();
        float first = lfo.generate();
        float second = lfo.generate();

        assertEquals(0.0f, first, 1e-6f);
        assertEquals(first, second, 1e-6f);
    }
}
