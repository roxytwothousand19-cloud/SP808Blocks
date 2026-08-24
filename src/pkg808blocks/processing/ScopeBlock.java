package pkg808blocks.processing;

import pkg808blocks.processing.SynthEnums.ScopeSource;

/**
 * Vangt samples op uit één instelbaar aftappunt in de DSP-keten. AudioEngine
 * roept {@link #captureSample(float)} alleen aan voor het blok dat
 * {@link #getSource()} op dat moment aanwijst (zie AudioEngine.run()) — dus
 * er wordt nooit werk verzet voor stadia die niemand bekijkt.
 *
 * getPathData() bouwt op verzoek een kant-en-klare SVG-pad-string ("M x,y L
 * x,y ..."), uitgelijnd op de meest recente stijgende zero-crossing zodat
 * het beeld niet elk frame heen-en-weer springt. Wordt aangeroepen vanaf de
 * FX-thread (via de bridge, elke requestAnimationFrame-tick op de pagina).
 *
 * Threading: captureSample() draait op de audio-thread, getPathData() op de
 * FX-thread. De ringbuffer zelf is een gewone (niet-volatile) array die we
 * bewust "best effort" lezen zonder locking — een sample die tijdens het
 * lezen nog wordt overschreven geeft in het ergste geval één rafelig punt in
 * de golfvorm, nooit een crash of vastloper, en dat weegt niet op tegen de
 * kosten van locking op de audio-thread. writeIndex/totalWritten/source zijn
 * wel volatile, zodat de FX-thread altijd de laatste stand ziet.
 */
public class ScopeBlock {

    private static final int RING_SIZE = 8192;
    private static final int TARGET_POINTS = 400; // ~1 punt per SVG-breedte-eenheid

    // Moet overeenkomen met svg/oscilloscope.svg: viewBox "0 0 400 200", met
    // een bronkeuze-tabstrip van 16 hoog bovenaan -- de golfvorm wordt dus
    // getekend in het overblijvende gebied (y: 16..200), niet de volle hoogte.
    private static final double SVG_WIDTH = 400.0;
    private static final double PLOT_TOP = 16.0;
    private static final double PLOT_HEIGHT = 200.0 - PLOT_TOP;

    /**
     * Vast weergavevenster: 50 ms is een compromis tussen de laagste (C1,
     * periode ~30,6 ms) en hoogste (B5, periode ~1,0 ms) noot op het klavier
     * — zie ons gesprek over vensterlengte. Nog niet noot-afhankelijk.
     */
    private static final double WINDOW_MS = 50.0;

    private final float[] ring = new float[RING_SIZE];
    private volatile int writeIndex = 0;
    private volatile long totalWritten = 0;

    private volatile ScopeSource source = ScopeSource.CHOFLN;
    private volatile double sampleRate = 44100.0;

    /** Door AudioEngine per sample aangeroepen, maar alléén voor het blok dat source aanwijst. */
    public void captureSample(float value) {
        ring[writeIndex] = value;
        writeIndex = (writeIndex + 1) % RING_SIZE;
        totalWritten++;
    }

    /** Door AudioEngine één keer bij het opstarten gezet, zodat het venster in samples klopt. */
    public void setSampleRate(double sampleRate) {
        this.sampleRate = sampleRate;
    }

    public ScopeSource getSource() {
        return source;
    }

    public void setSource(ScopeSource source) {
        this.source = (source != null) ? source : ScopeSource.CHOFLN;
    }

    /** String-overload voor de SVG-bridge: JS kan geen Java-enum aanleveren. */
    public void setSource(String label) {
        setSource(SynthEnums.fromLabel(ScopeSource.class, label));
    }

    /**
     * Bouwt de SVG-pad-string voor het huidige weergavevenster, uitgelijnd
     * op de meest recente stijgende zero-crossing. Levert een lege string
     * als er nog niet genoeg data is (vlak na opstarten).
     */
    public String getPathData() {
        int windowSamples = (int) Math.round((WINDOW_MS / 1000.0) * sampleRate);
        windowSamples = Math.max(2, Math.min(windowSamples, RING_SIZE - 1));

        long available = Math.min(totalWritten, RING_SIZE);
        if (available < windowSamples) {
            return ""; // nog niet genoeg data
        }

        int latestIndex = ((writeIndex - 1) % RING_SIZE + RING_SIZE) % RING_SIZE;
        int maxLookback = (int) (available - windowSamples);

        int backOffset = findRisingZeroCrossing(latestIndex, maxLookback, windowSamples);
        int startIndex = ((latestIndex - backOffset) % RING_SIZE + RING_SIZE) % RING_SIZE;

        return buildPath(startIndex, windowSamples);
    }

    /**
     * Zoekt terug vanaf de meest recente sample naar de dichtstbijzijnde
     * stijgende zero-crossing (vorige sample < 0, huidige sample >= 0),
     * hoogstens maxLookback samples terug. Geeft windowSamples terug (dus
     * geen uitlijning, gewoon het laatste venster) als er niks gevonden is —
     * beter een niet-uitgelijnd beeld dan een vastgelopen scope.
     */
    private int findRisingZeroCrossing(int latestIndex, int maxLookback, int windowSamples) {
        for (int back = windowSamples; back <= maxLookback; back++) {
            int idx = ((latestIndex - back) % RING_SIZE + RING_SIZE) % RING_SIZE;
            int prevIdx = (idx - 1 + RING_SIZE) % RING_SIZE;
            if (ring[prevIdx] < 0f && ring[idx] >= 0f) {
                return back;
            }
        }
        return windowSamples;
    }

    private String buildPath(int startIndex, int windowSamples) {
        int stride = Math.max(1, windowSamples / TARGET_POINTS);
        int pointCount = Math.max(1, windowSamples / stride);

        StringBuilder sb = new StringBuilder(pointCount * 10);
        double xStep = SVG_WIDTH / Math.max(1, pointCount - 1);
        double halfPlotHeight = PLOT_HEIGHT / 2.0;
        double centerY = PLOT_TOP + halfPlotHeight;

        for (int p = 0; p < pointCount; p++) {
            int idx = (startIndex + p * stride) % RING_SIZE;
            float value = Math.max(-1f, Math.min(1f, ring[idx]));
            double x = p * xStep;
            double y = centerY - (value * halfPlotHeight);
            sb.append(p == 0 ? 'M' : 'L').append(' ')
              .append(round2(x)).append(',').append(round2(y)).append(' ');
        }
        return sb.toString();
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
