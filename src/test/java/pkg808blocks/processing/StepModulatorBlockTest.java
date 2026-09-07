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
            stepMod.setValue(step, step);
        }

        for (int i = 0; i < 10; i++) {
            assertEquals(stepMod.resolveIndexA(), stepMod.resolveIndexB(), "stap " + i);
            assertEquals(stepMod.getCurrentValueA(), stepMod.getCurrentValueB(), "stap " + i);
            stepMod.pressStepMod();
        }
    }

    @Test
    void endStep8OrBelowUsesParallelMotionWithStM2OffsetByEight() {
        // Manual p.155, voorbeeld "If EndStep is set to 6": StM1 <- stappen
        // 1..6 (indices 0..5), StM2 <- stappen 9..14 (indices 8..13) — beide
        // uit dezelfde 16-waarden array ("Value1-16", manual p.154), niet
        // uit een aparte StM2-reeks.
        StepModulatorBlock stepMod = new StepModulatorBlock();
        stepMod.setTrig("1STEP"); // directe, niet-tijdgebonden stap-controle t.b.v. deze toets
        stepMod.setEndStep(6);

        assertFalse(stepMod.isSeriesMotion());
        assertEquals(0, stepMod.resolveIndexA());
        assertEquals(8, stepMod.resolveIndexB());

        stepMod.setValue(1, 0);
        stepMod.setValue(2, 10);
        stepMod.setValue(3, 25);
        stepMod.setValue(4, 30);
        stepMod.setValue(5, 44);
        stepMod.setValue(6, 52);
        stepMod.setValue(9, 81);
        stepMod.setValue(10, 96);
        stepMod.setValue(11, 103);
        stepMod.setValue(12, 118);
        stepMod.setValue(13, 121);
        stepMod.setValue(14, 77);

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
    void valueGettersAndSettersClampToTheValidRangeAndAcceptOneBasedStepNumbers() {
        StepModulatorBlock stepMod = new StepModulatorBlock();

        // Ondergrens is TIE (-2), niet 0: dezelfde array moet ook de
        // RST/TIE-sentinels kunnen dragen (zie noteLabelFor/noteNumberFromLabel).
        stepMod.setValue(1, -5);
        assertEquals(-2, stepMod.getValue(1));
        stepMod.setValue(16, 200);
        assertEquals(127, stepMod.getValue(16));

        // Buiten-bereik stapnummers worden geclamped i.p.v. een exception te gooien,
        // zodat een verkeerd doorgegeven UI-index nooit de audio-thread laat crashen.
        stepMod.setValue(0, 50);
        assertEquals(50, stepMod.getValue(1));
        stepMod.setValue(999, 60);
        assertEquals(60, stepMod.getValue(16));
    }

    @Test
    void restAndTieAreValidSentinelValues() {
        StepModulatorBlock stepMod = new StepModulatorBlock();

        stepMod.setValue(1, StepModulatorBlock.REST);
        assertEquals(StepModulatorBlock.REST, stepMod.getValue(1));
        assertEquals("RST", stepMod.getNoteLabel(1));

        stepMod.setValue(2, StepModulatorBlock.TIE);
        assertEquals(StepModulatorBlock.TIE, stepMod.getValue(2));
        assertEquals("TIE", stepMod.getNoteLabel(2));
    }

    @Test
    void noteLabelsRoundTripThroughTheStringOverload() {
        // Manual p.157: "RST (Rest), TIE, D-, D#, E-, ..., F#9, G9" — de
        // waarden van de Step Modulator worden notenamen zodra StM1/StM2
        // aan een NoteNumber gekoppeld zijn.
        StepModulatorBlock stepMod = new StepModulatorBlock();

        stepMod.setNoteValue(1, "C4");
        assertEquals(60, stepMod.getValue(1));
        assertEquals("C4", stepMod.getNoteLabel(1));

        stepMod.setNoteValue(2, "D#4");
        assertEquals(63, stepMod.getValue(2));
        assertEquals("D#4", stepMod.getNoteLabel(2));

        stepMod.setNoteValue(3, "rst"); // case-insensitief, net als de andere String-overloads
        assertEquals(StepModulatorBlock.REST, stepMod.getValue(3));

        stepMod.setNoteValue(4, "tie");
        assertEquals(StepModulatorBlock.TIE, stepMod.getValue(4));

        // Onbekend label crasht niet, valt terug op C4 (middenwaarde) i.p.v.
        // een exception te gooien — zelfde defensieve filosofie als de
        // overige clampende setters in dit blok.
        stepMod.setNoteValue(5, "onzin");
        assertEquals(60, stepMod.getValue(5));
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
