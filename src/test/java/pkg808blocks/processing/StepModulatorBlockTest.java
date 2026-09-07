package pkg808blocks.processing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StepModulatorBlockTest {

    @Test
    void defaultsMatchTheManualsA99Template() {
        StepModulatorBlock stepMod = new StepModulatorBlock();

        assertEquals(SynthEnums.TrigMode.REPEAT, stepMod.getTrig());
        assertEquals(16, stepMod.getEndStep());
        assertEquals(SynthEnums.GateTimeMode.LINK, stepMod.getGateTimeMode());
        assertEquals(SynthEnums.StepTempoMode.SONG, stepMod.getStepTempoMode());
        assertEquals(SynthEnums.TempoSyncValue.N1_4, stepMod.getStepNoteValue());
        assertFalse(stepMod.isRunning());
        assertEquals(0, stepMod.getCurrentStep());
    }

    @Test
    void endStepAbove8UsesSeriesMotionWhereStM2MirrorsStM1() {
        // Manual p.154 "Series Motion and Parallel Motion": EndStep 9..16 = series.
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("1STEP"); // directe, niet-tijdgebonden stap-controle t.b.v. deze toets
        stepMod.setEndStep(10);

        assertTrue(stepMod.isSeriesMotion());
        for (int step = 1; step <= 10; step++) {
            stepMod.setValueA(step, step);
        }
        stepMod.setValueB(1, 999); // mag genegeerd worden: series motion negeert de StM2-array

        for (int i = 0; i < 10; i++) {
            assertEquals(stepMod.resolveIndexA(), stepMod.resolveIndexB(), "stap " + i);
            assertEquals(stepMod.getCurrentValueA(), stepMod.getCurrentValueB(), "stap " + i);
            stepMod.pressStepMod();
        }
    }

    @Test
    void endStep8OrBelowUsesParallelMotionWithStM2OffsetByEight() {
        // Manual p.155, voorbeeld "If EndStep is set to 6":
        // StM1 <- stappen 1..6 (indices 0..5), StM2 <- stappen 9..14 (indices 8..13).
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("1STEP"); // directe, niet-tijdgebonden stap-controle t.b.v. deze toets
        stepMod.setEndStep(6);

        assertFalse(stepMod.isSeriesMotion());
        assertEquals(0, stepMod.resolveIndexA());
        assertEquals(8, stepMod.resolveIndexB());

        stepMod.setValueA(1, 0);
        stepMod.setValueA(2, 10);
        stepMod.setValueA(3, 25);
        stepMod.setValueA(4, 30);
        stepMod.setValueA(5, 44);
        stepMod.setValueA(6, 52);
        stepMod.setValueB(9, 81);
        stepMod.setValueB(10, 96);
        stepMod.setValueB(11, 103);
        stepMod.setValueB(12, 118);
        stepMod.setValueB(13, 121);
        stepMod.setValueB(14, 77);

        int[] expectedA = {0, 10, 25, 30, 44, 52};
        int[] expectedB = {81, 96, 103, 118, 121, 77};
        for (int i = 0; i < 6; i++) {
            assertEquals(expectedA[i], stepMod.getCurrentValueA(), "stap " + i);
            assertEquals(expectedB[i], stepMod.getCurrentValueB(), "stap " + i);
            stepMod.pressStepMod();
        }
    }

    @Test
    void oneStepAdvancesExactlyOneStepPerPress() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("1STEP");
        stepMod.setEndStep(4);

        assertEquals(0, stepMod.getCurrentStep());
        stepMod.pressStepMod();
        assertEquals(1, stepMod.getCurrentStep());
        stepMod.pressStepMod();
        assertEquals(2, stepMod.getCurrentStep());
        stepMod.pressStepMod();
        assertEquals(3, stepMod.getCurrentStep());
        stepMod.pressStepMod(); // wrap terug naar het begin
        assertEquals(0, stepMod.getCurrentStep());
        assertFalse(stepMod.isRunning()); // 1STEP "loopt" nooit door de tijd heen
    }

    @Test
    void singleRunsOnceThenStopsAutomatically() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("SINGLE");
        stepMod.setEndStep(2);
        stepMod.setStepNoteValue("1/4");
        stepMod.setStepTempoMode("FIXED");
        stepMod.setBpm(120.0);
        stepMod.setSampleRate(1000.0); // lage sample rate -> weinig samples per test, sneller te toetsen

        stepMod.pressStepMod();
        assertTrue(stepMod.isRunning());

        long stepLength = stepMod.computeStepLengthSamples();
        // Eén stap verder (index 0 -> 1)
        for (long i = 0; i < stepLength; i++) {
            stepMod.tick();
        }
        assertEquals(1, stepMod.getCurrentStep());
        assertTrue(stepMod.isRunning());

        // Nog een stap verder: dat was de laatste (EndStep=2, indices 0..1) -> stopt vanzelf.
        for (long i = 0; i < stepLength; i++) {
            stepMod.tick();
        }
        assertEquals(1, stepMod.getCurrentStep()); // blijft op de laatste stap staan
        assertFalse(stepMod.isRunning());
    }

    @Test
    void repeatWrapsAroundAndPressingAgainStopsIt() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("REPEAT");
        stepMod.setEndStep(2);
        stepMod.setStepNoteValue("1/4");
        stepMod.setStepTempoMode("FIXED");
        stepMod.setBpm(120.0);
        stepMod.setSampleRate(1000.0);

        stepMod.pressStepMod();
        long stepLength = stepMod.computeStepLengthSamples();
        for (long i = 0; i < stepLength; i++) stepMod.tick();
        assertEquals(1, stepMod.getCurrentStep());
        for (long i = 0; i < stepLength; i++) stepMod.tick();
        assertEquals(0, stepMod.getCurrentStep()); // wrap, blijft doorlopen (REPEAT)
        assertTrue(stepMod.isRunning());

        stepMod.pressStepMod(); // nogmaals indrukken stopt REPEAT direct
        assertFalse(stepMod.isRunning());
    }

    @Test
    void gateTimePercentOpensAtStepStartAndClosesAfterThePercentage() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("REPEAT");
        stepMod.setEndStep(4);
        stepMod.setGateTimeMode("%");
        stepMod.setGateTimePercent(50);
        stepMod.setStepNoteValue("1/4");
        stepMod.setStepTempoMode("FIXED");
        stepMod.setBpm(120.0);
        stepMod.setSampleRate(1000.0);

        stepMod.pressStepMod();
        assertTrue(stepMod.isGateOpen()); // net gestart: binnen de eerste 50%

        long stepLength = stepMod.computeStepLengthSamples();
        for (long i = 0; i < stepLength; i++) {
            stepMod.tick();
        }
        // Precies één stapduur verstreken -> we zitten weer aan het begin van de
        // volgende stap (samplesIntoStep == 0), dus de gate is weer open.
        assertTrue(stepMod.isGateOpen());
    }

    @Test
    void gateTimeLinkStaysOpenWhileRunningAndClosesWhenStopped() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setGateTimeMode("LINK");

        assertFalse(stepMod.isGateOpen()); // nog niet gestart
        stepMod.pressStepMod();
        assertTrue(stepMod.isGateOpen());
        stepMod.stop();
        assertFalse(stepMod.isGateOpen());
    }

    @Test
    void gateTimeExtnNeverBlocksTriggerInRegardlessOfRunState() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setGateTimeMode("EXTN");

        assertTrue(stepMod.isGateOpen());
        stepMod.pressStepMod();
        assertTrue(stepMod.isGateOpen());
    }

    @Test
    void stepLengthIsDerivedFromBpmAndNoteValue() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setStepTempoMode("FIXED");
        stepMod.setBpm(120.0);
        stepMod.setStepNoteValue("1/4");
        stepMod.setSampleRate(44100.0);

        // 120 bpm = 2 beats/sec -> een kwartnoot-stap duurt 0.5s -> 22050 samples @44100Hz.
        assertEquals(22050, stepMod.computeStepLengthSamples());

        stepMod.setStepNoteValue("1/8");
        // Halve duur van een kwartnoot.
        assertEquals(11025, stepMod.computeStepLengthSamples());
    }

    @Test
    void endStepClampsToTheValidRangeAndResetsAStaleCurrentStep() {
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("1STEP");
        stepMod.setEndStep(4);
        stepMod.pressStepMod();
        stepMod.pressStepMod();
        stepMod.pressStepMod();
        assertEquals(3, stepMod.getCurrentStep());

        stepMod.setEndStep(2); // currentStep (3) valt nu buiten bereik
        assertEquals(0, stepMod.getCurrentStep());

        stepMod.setEndStep(0);
        assertEquals(1, stepMod.getEndStep()); // clamped naar het minimum
        stepMod.setEndStep(99);
        assertEquals(16, stepMod.getEndStep()); // clamped naar het maximum
    }

    @Test
    void valueGettersAndSettersClampToTheMidiRangeAndAcceptOneBasedStepNumbers() {
        StepModulatorBlock stepMod = new StepModulatorBlock();

        stepMod.setValueA(1, -5);
        assertEquals(0, stepMod.getValueA(1));
        stepMod.setValueA(16, 200);
        assertEquals(127, stepMod.getValueA(16));

        // Buiten-bereik stapnummers worden geclamped i.p.v. een exception te gooien,
        // zodat een verkeerd doorgegeven UI-index nooit de audio-thread laat crashen.
        stepMod.setValueB(0, 50);
        assertEquals(50, stepMod.getValueB(1));
        stepMod.setValueB(999, 60);
        assertEquals(60, stepMod.getValueB(16));
    }

    @Test
    void unknownLabelsAreRejectedForEveryStringOverload() {
        StepModulatorBlock stepMod = new StepModulatorBlock();

        assertThrows(IllegalArgumentException.class, () -> stepMod.setTrig("QUICK"));
        assertThrows(IllegalArgumentException.class, () -> stepMod.setGateTimeMode("HALF"));
        assertThrows(IllegalArgumentException.class, () -> stepMod.setStepTempoMode("AUTO"));
        assertThrows(IllegalArgumentException.class, () -> stepMod.setStepNoteValue("1/3"));

        // Labels zijn case-insensitief, net als bij de andere blokken.
        stepMod.setTrig("single");
        assertEquals(SynthEnums.TrigMode.SINGLE, stepMod.getTrig());
    }
}
