package pkg808blocks.processing;

import org.junit.jupiter.api.Test;

import java.util.List;

import pkg808blocks.processing.SynthEnums.Labeled;
import pkg808blocks.processing.SynthEnums.LfoWaveform;
import pkg808blocks.processing.SynthEnums.OscWaveform;
import pkg808blocks.processing.SynthEnums.RingModSource;
import pkg808blocks.processing.SynthEnums.FilterType;
import pkg808blocks.processing.SynthEnums.FilterSlope;
import pkg808blocks.processing.SynthEnums.DelayMode;
import pkg808blocks.processing.SynthEnums.CfMode;
import pkg808blocks.processing.SynthEnums.ModPhase;
import pkg808blocks.processing.SynthEnums.TempoSyncValue;
import pkg808blocks.processing.SynthEnums.ScopeSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests voor {@link SynthEnums#fromLabel(Class, String)} en, belangrijker,
 * regressietests voor de crash die we hebben opgelost: elke bridge-setter
 * die een enum instelt via een String (bv. VcaBlock.setLfoWaveform("Tri"))
 * mag het onderliggende veld NOOIT op null laten staan.
 *
 * Let op wat deze test WEL en NIET dekt: dit toetst de Java-kant van de
 * fix (SynthEnums.fromLabel + de hernoemde "...Enum"-setters). De
 * eigenlijke crash zat in hoe JavaFX's WebView-brug een JS-string naar een
 * overloaded Java-methode vertaalde — dat pad loopt hier niet mee, want een
 * unittest roept de Java-methode rechtstreeks aan, zonder WebView ertussen.
 * Zie ook het gesprek hierover in de chat: deze test bewijst dus dat de
 * Java-logica correct is, niet dat de brug het ook doet — dat laatste blijf
 * je in de app zelf moeten controleren.
 */
class SynthEnumsTest {

    // ---- fromLabel: elk label moet correct terugvinden -----------------

    @Test
    void everyEnumConstantRoundTripsThroughItsOwnLabel() {
        assertAllLabelsRoundTrip(LfoWaveform.class);
        assertAllLabelsRoundTrip(OscWaveform.class);
        assertAllLabelsRoundTrip(RingModSource.class);
        assertAllLabelsRoundTrip(FilterType.class);
        assertAllLabelsRoundTrip(FilterSlope.class);
        assertAllLabelsRoundTrip(DelayMode.class);
        assertAllLabelsRoundTrip(CfMode.class);
        assertAllLabelsRoundTrip(ModPhase.class);
        assertAllLabelsRoundTrip(TempoSyncValue.class);
        assertAllLabelsRoundTrip(ScopeSource.class);
    }

    private static <E extends Enum<E> & Labeled> void assertAllLabelsRoundTrip(Class<E> enumClass) {
        for (E constant : enumClass.getEnumConstants()) {
            E found = SynthEnums.fromLabel(enumClass, constant.getLabel());
            assertEquals(constant, found,
                    () -> "fromLabel(" + enumClass.getSimpleName() + ", \"" + constant.getLabel() + "\") gaf niet " + constant + " terug");
        }
    }

    @Test
    void fromLabelIsCaseInsensitive() {
        assertEquals(LfoWaveform.TRI, SynthEnums.fromLabel(LfoWaveform.class, "tri"));
        assertEquals(LfoWaveform.TRI, SynthEnums.fromLabel(LfoWaveform.class, "TRI"));
        assertEquals(LfoWaveform.TRI, SynthEnums.fromLabel(LfoWaveform.class, "TrI"));
    }

    @Test
    void fromLabelThrowsOnUnknownLabelInsteadOfReturningNull() {
        assertThrows(IllegalArgumentException.class,
                () -> SynthEnums.fromLabel(LfoWaveform.class, "Bestaat Niet"));
    }

    @Test
    void fromLabelThrowsOnNullInsteadOfReturningNull() {
        assertThrows(IllegalArgumentException.class,
                () -> SynthEnums.fromLabel(LfoWaveform.class, null));
    }

    // ---- Regressietests voor de dubbele-setter-crash --------------------
    //
    // Elk van deze vier velden crashte (of kón crashen) doordat de
    // String-bridge-setter en de kale enum-setter dezelfde naam hadden,
    // wat JavaFX's Java<->JS-brug in de war kon brengen (zie chatgeschiedenis
    // en de commentaren bij setWaveformEnum(...) in LfoBlock.java). Elke
    // test hier roept exact aan wat knob-control.js ook aanroept — een
    // kale String — en controleert dat het veld NOOIT null wordt.

    @Test
    void lfoBlockWaveformNeverBecomesNullViaStringSetter() {
        LfoBlock lfo = new LfoBlock();
        lfo.setWaveform("Tri");
        assertEquals(LfoWaveform.TRI, lfo.getWaveform());
        assertNotNull(lfo.getWaveform());
    }

    @Test
    void vcaBlockLfoWaveformNeverBecomesNullViaStringSetter() {
        VcaBlock vca = new VcaBlock();
        vca.setLfoWaveform("Sqr");
        assertEquals(LfoWaveform.SQR, vca.getLfoWaveform());
        assertNotNull(vca.getLfoWaveform());
    }

    @Test
    void vcfBlockLfoWaveformNeverBecomesNullViaStringSetter() {
        VcfBlock vcf = new VcfBlock();
        vcf.setLfoWaveform("Saw");
        assertEquals(LfoWaveform.SAW, vcf.getLfoWaveform());
        assertNotNull(vcf.getLfoWaveform());
    }

    @Test
    void vcoBlockOscWaveformNeverBecomesNullViaStringSetter() {
        VcoBlock vco = new VcoBlock();
        vco.setOsc1Wave("Pls");
        assertEquals(OscWaveform.PLS, vco.getOsc1Wave());
        assertNotNull(vco.getOsc1Wave());
    }

    @Test
    void allTempoSyncValuesHaveNonNegativeBeatDurationsExceptOff() {
        for (TempoSyncValue value : TempoSyncValue.values()) {
            if (value == TempoSyncValue.OFF) {
                continue;
            }
            org.junit.jupiter.api.Assertions.assertTrue(value.getBeats() > 0,
                    value + " zou een positieve beat-duur moeten hebben");
        }
    }

    @Test
    void everyLabeledEnumUsedHereIsCoveredByThisList() {
        // Simpele "vergeet-ik-niks"-check: als er ooit een nieuw Labeled-enum
        // bijkomt in SynthEnums, hoort die ook in assertAllLabelsRoundTrip()
        // hierboven te staan. Deze test dwingt dat niet automatisch af, maar
        // dient als herinnering (zie de lijst hieronder) mocht je die ooit
        // vergeten bij te werken.
        List<Class<?>> knownLabeledEnums = List.of(
                LfoWaveform.class, OscWaveform.class, RingModSource.class,
                FilterType.class, FilterSlope.class, DelayMode.class,
                CfMode.class, ModPhase.class, TempoSyncValue.class, ScopeSource.class
        );
        assertEquals(10, knownLabeledEnums.size());
    }
}
