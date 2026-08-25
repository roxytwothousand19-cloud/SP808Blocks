package pkg808blocks.gui;

import javafx.application.Platform;
import javafx.scene.web.WebEngine;
import main.java.pkg808blocks.processing.SynthCommon;
import main.java.pkg808blocks.processing.VcaBlock;
import main.java.pkg808blocks.processing.VcfBlock;
import main.java.pkg808blocks.processing.DelayBlock;
import main.java.pkg808blocks.processing.LfoBlock;
import main.java.pkg808blocks.processing.VcoBlock;
import main.java.pkg808blocks.processing.ChorusFlangerBlock;
import main.java.pkg808blocks.processing.ScopeBlock;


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

    private final SynthCommon common;
    //Signal Generators
    private final LfoBlock lfo;
    private final VcoBlock vco;
    //Signal Processors
    private final VcfBlock vcf;
    private final VcaBlock vca;
    private final DelayBlock delay;
    private final ChorusFlangerBlock chofln;
    private final ScopeBlock scope;

    public SynthWebBridge(WebEngine webEngine,
                           SynthCommon common,
                           VcoBlock vco, VcfBlock vcf, VcaBlock vca,
                           LfoBlock lfo, DelayBlock delay, ChorusFlangerBlock chofln,
                           ScopeBlock scope) {
        this.webEngine = webEngine;
        this.common = common;
        this.vco = vco;
        this.vcf = vcf;
        this.vca = vca;
        this.lfo = lfo;
        this.delay = delay;
        this.chofln = chofln;
        this.scope = scope;
    }

    // Getters — this is the entire "API" the page needs. JS reaches the
    // actual functionality via bridge.getCommon().setTriggerIn(...), etc.
    public SynthCommon getCommon() { return common; }
    public VcoBlock getVco()       { return vco; }
    public VcfBlock getVcf()       { return vcf; }
    public VcaBlock getVca()       { return vca; }
    public LfoBlock getLfo()       { return lfo; }
    public DelayBlock getDelay()   { return delay; }
    public ChorusFlangerBlock getChofln() { return chofln; }
    public ScopeBlock getScope()   { return scope; }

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
/**
 * Threading — de kern staat in runOnFx(...): 
 * elke methode die de bridge ontvangt vanuit de pagina draait altijd al op de JavaFX 
 * Application Thread (dat regelt de WebView zelf), dus die relays kunnen direct doorschakelen zonder gedoe. 
 * Alleen de andere kant — Java die iets terug naar de pagina pusht (pushLabel) — moet gegarandeerd 
 * via de FX-thread, want die aanroep kan in de toekomst ook vanaf de audio-thread komen. 
 * Vandaar die ene helper-methode die dat afdwingt, ongeacht wie 'm aanroept.
 * @param action
 */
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
