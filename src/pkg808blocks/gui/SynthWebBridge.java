package pkg808blocks.gui;

import javafx.application.Platform;
import javafx.scene.web.WebEngine;

/**
 * Exposed to the WebView's JS engine as e.g. window.setMember("bridge", this).
 *
 * This class holds NO parameters and does NO relaying itself — it's purely
 * a registry. The page calls straight into a module's own public methods,
 * e.g. from an SVG control:
 *
 *   bridge.getVco().setOsc1Width(50)
 *
 * JavaFX's Java<->JS bridge proxies any Java object returned from a public
 * method, so this works transparently — no per-parameter glue code needed
 * here at all.
 *
 * Threading contract:
 *   - Every method call arriving FROM the page (i.e. any module method
 *     invoked via bridge.getXxx().someSetter(...)) runs on the JavaFX
 *     Application Thread — the WebView guarantees that. So module setters
 *     can be called directly from JS without extra synchronization on this
 *     side.
 *   - The reverse direction — a module pushing something back INTO the
 *     page (e.g. reflecting a state change) — is NOT automatically safe,
 *     because that call may originate from the realtime audio thread.
 *     WebEngine may only be touched from the FX thread, so any push-back
 *     must go through runOnFx(...) below. pushLabel(...) is provided here
 *     as a shared utility so modules don't each need their own copy.
 *   - This bridge cannot enforce it, but each module's own setters must
 *     still be safe to be written from the FX thread while that module's
 *     generate()/process() runs concurrently on the audio thread — in
 *     practice that means storing incoming parameters in `volatile` fields
 *     (see CommonModule for an example).
 */
public class SynthWebBridge {

    private final WebEngine webEngine;

    private final CommonModule common;
    private final VcoModule vco;
    private final VcfModule vcf;
    private final VcaModule vca;
    private final LfoModule lfo;
    private final DelayModule delay;
    private final ChoFlnModule chofln;

    public SynthWebBridge(WebEngine webEngine,
                           CommonModule common,
                           VcoModule vco, VcfModule vcf, VcaModule vca,
                           LfoModule lfo, DelayModule delay, ChoFlnModule chofln) {
        this.webEngine = webEngine;
        this.common = common;
        this.vco = vco;
        this.vcf = vcf;
        this.vca = vca;
        this.lfo = lfo;
        this.delay = delay;
        this.chofln = chofln;
    }

    // Getters — this is the entire "API" the page needs. JS reaches the
    // actual functionality via bridge.getCommon().setTriggerIn(...), etc.
    public CommonModule getCommon() { return common; }
    public VcoModule getVco()       { return vco; }
    public VcfModule getVcf()       { return vcf; }
    public VcaModule getVca()       { return vca; }
    public LfoModule getLfo()       { return lfo; }
    public DelayModule getDelay()   { return delay; }
    public ChoFlnModule getChofln() { return chofln; }

    // =====================================================================
    // Java -> page push-back. Always funnels through the FX thread,
    // regardless of which thread calls it from. Shared here so individual
    // modules don't need their own copy of this plumbing.
    // =====================================================================

    /** Sets an element's text content in the page — safe from any thread. */
    public void pushLabel(String elementId, String text) {
        runOnFx(() -> webEngine.executeScript(
                "var el = document.getElementById(" + jsStr(elementId) + "); "
                        + "if (el) el.textContent = " + jsStr(text) + ";"
        ));
    }

    private void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }

    private static String jsStr(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
}
