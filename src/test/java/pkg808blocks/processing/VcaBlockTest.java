package pkg808blocks.processing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unittests voor {@link VcaBlock}. Zie src/doc/README_VcaBlock.md voor de
 * volledige wiskundige onderbouwing van elke formule die hier getoetst
 * wordt — de sectienummers in de commentaren hieronder verwijzen daarnaar.
 *
 * Testopzet: we gebruiken bewust een sampleRate van 1000 Hz i.p.v. de
 * normale 44100/32000. Bij attack/decay/release = 0 (de standaardwaarde)
 * geldt T = MIN_TIME_S = 1 ms (zie README §3.1), en bij 1000 Hz is 1 ms
 * precies 1 sample. Dat maakt elke envelopefase in exact één process()-
 * aanroep voltooid, met een exacte (geen "ongeveer") uitkomst — handig om
 * te lezen én om te schrijven, zonder dat we de eigenlijke logica anders
 * testen dan bij de "echte" samplerate.
 */
class VcaBlockTest {

    private static final float TEST_SAMPLE_RATE = 1000f;

    @Test
    void isSilentBeforeAnyTrigger() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);

        // IDLE: envLevel = 0, dus elke input wordt vermenigvuldigd met 0.
        assertEquals(0f, vca.process(1f));
        assertFalse(vca.isActive());
    }

    @Test
    void attackReachesFullLevelInOneSampleAtFastestSetting() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        // attack staat standaard al op 0 (= snelste, 1 ms, zie README §3.1)

        vca.triggerOn(100);
        float afterOneSample = vca.process(1f);

        assertEquals(1f, afterOneSample, 1e-6f);
        assertTrue(vca.isActive());
    }

    @Test
    void decayMovesTowardConfiguredSustainLevel() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        vca.setEnvS(50); // sustain = 50% i.p.v. de standaard 100%, anders is
                          // decay een no-op (zie README §3.2, punt 1)

        vca.triggerOn(100);
        vca.process(1f);              // 1 sample: ATTACK -> piek (1.0), staat schakelt naar DECAY
        float afterDecay = vca.process(1f); // 1 sample: DECAY -> sustain-niveau

        assertEquals(0.5f, afterDecay, 1e-6f);
    }

    @Test
    void sustainHoldsItsLevelIndefinitely() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        vca.setEnvS(50);
        vca.triggerOn(100);
        vca.process(1f); // ATTACK -> piek
        vca.process(1f); // DECAY -> sustain-niveau (0.5)

        // Sustain heeft geen tijdscomponent (README §3.2, punt 1): net zo
        // vaak process() aanroepen als je wilt, het niveau blijft gelijk
        // zolang Trigger In niet naar "Off" gaat.
        for (int i = 0; i < 5; i++) {
            assertEquals(0.5f, vca.process(1f), 1e-6f);
        }
    }

    @Test
    void releaseReturnsToZeroAndDeactivates() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        vca.setEnvS(50);
        vca.triggerOn(100);
        vca.process(1f); // ATTACK -> piek
        vca.process(1f); // DECAY -> sustain (0.5)

        vca.triggerOff();
        float afterRelease = vca.process(1f); // 1 sample release bij release=0 (snelste)

        assertEquals(0f, afterRelease, 1e-6f);
        assertFalse(vca.isActive());
    }

    /**
     * Test het ontwerpdetail uit README §3.2, punt 2: Release begint altijd
     * vanaf het ACTUELE envelopeniveau, niet vanaf de piekwaarde 1.0. We
     * kiezen hier een langzame release (zodat één sample 'm niet meteen
     * afmaakt) en rekenen de verwachte uitkomst na met dezelfde formule als
     * VcaBlock's (private) mapTime()/advanceEnvelope() — zie README §3.1
     * en §3.2 voor de afleiding.
     */
    @Test
    void releaseStartsFromCurrentLevelNotFromPeak() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        vca.setEnvS(50);   // sustain-niveau waar we vanaf gaan releasen
        vca.setEnvR(50);   // een release die niet in 1 sample klaar is

        vca.triggerOn(100);
        vca.process(1f); // ATTACK -> piek (1.0)
        vca.process(1f); // DECAY -> sustain (0.5) — dit is releaseStartLevel zodra we loslaten
        vca.triggerOff();
        float afterOneReleaseSample = vca.process(1f);

        // Zelfde exponentiële tijd-mapping als in mapTime() (README §3.1):
        double t = 0.001 * Math.pow(20.0 / 0.001, 50 / 100.0);
        double expectedStep = 0.5 / (t * TEST_SAMPLE_RATE);   // releaseStartLevel = 0.5, NIET 1.0
        double expectedLevel = 0.5 - expectedStep;

        assertEquals((float) expectedLevel, afterOneReleaseSample, 1e-4f);

        // Zou release ten onrechte vanaf de piek (1.0) beginnen, dan was de
        // stap twee keer zo groot geweest en dit zou falen:
        double wrongStepFromPeak = 1.0 / (t * TEST_SAMPLE_RATE);
        double wrongLevel = 1.0 - wrongStepFromPeak;
        assertFalse(Math.abs(wrongLevel - afterOneReleaseSample) < 1e-4f,
                "Release lijkt vanaf de piekwaarde te zijn gestart in plaats van vanaf het actuele niveau");
    }

    /**
     * Toetst de Velo Sens-formule uit README §4.3: bij velocitySens = 100
     * moet de gain volledig proportioneel worden aan velocity/127. Door
     * envDepth op 0 te zetten heeft het envelopeniveau (nog "in beweging"
     * tijdens Attack) geen invloed op de uitkomst, zodat alleen de
     * velocity-term getoetst wordt.
     */
    @Test
    void velocitySensitivityIsFullyProportionalAtMaxSetting() {
        VcaBlock vca = new VcaBlock(TEST_SAMPLE_RATE);
        vca.setInitialGain(100); // base = 1.0
        vca.setEnvDepth(0);      // envelope draagt niets bij
        vca.setVeloSens(100);    // volledig proportioneel aan velocity

        vca.triggerOn(64);
        float gain = vca.process(1f);

        assertEquals(64f / 127f, gain, 1e-5f);
    }

    @Test
    void settersClampToTheirDocumentedRange() {
        VcaBlock vca = new VcaBlock();

        vca.setInitialGain(-10);
        assertEquals(0, vca.getInitialGain());
        vca.setInitialGain(150);
        assertEquals(100, vca.getInitialGain());

        vca.setEnvDepth(999);
        assertEquals(200, vca.getEnvDepth()); // envDepth loopt tot 200, zie README §4.2

        vca.setEnvA(-1);
        assertEquals(0, vca.getEnvA());
    }
}
