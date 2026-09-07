package pkg808blocks.gui;

import javafx.concurrent.Worker;
import javafx.scene.web.WebEngine;
import netscape.javascript.JSObject;

import pkg808blocks.processing.AudioEngine;
import pkg808blocks.processing.SynthPatch;

/**
 * Losse logica-controller: bouwt de synth-blocks op (via {@link SynthPatch})
 * en koppelt de {@link SynthWebBridge} aan de pagina zodra die klaar is.
 *
 * SynthMain blijft hiermee dun — die regelt alleen WebView/WebEngine en het
 * laden van index.xhtml; alle domeinopbouw en bridge-registratie zit hier.
 *
 * Waarom een listener op de LoadWorker-state, in plaats van de bridge direct
 * na webEngine.load(...) te zetten: het JS-'window' van de pagina bestaat pas
 * zodra het document daadwerkelijk geladen is. Roep je setMember(...) eerder
 * aan, dan is er nog geen bruikbaar window. Bijkomend voordeel: als de pagina
 * ooit opnieuw laadt, is dat window een compleet nieuwe JS-context — deze
 * listener blijft actief en herstelt de bridge dan automatisch, in plaats van
 * dat één eenmalige aanroep na de eerste load voldoende zou zijn.
 *
 * Threading: WebEngine-status verandert altijd op de JavaFX Application
 * Thread, dus deze listener (en dus attachBridge()) draait daar ook al —
 * geen Platform.runLater(...) nodig voor deze aanroep zelf.
 */
public class SynthDomController {

    private final WebEngine webEngine;
    private final SynthPatch patch;
    private final SynthWebBridge bridge;
    private final AudioEngine audioEngine;

    public SynthDomController(WebEngine webEngine) {
        this.webEngine = webEngine;
        this.patch = buildPatch();
        this.bridge = new SynthWebBridge(
                webEngine,
                patch.getCommon(),
                patch.getVco(),
                patch.getVcf(),
                patch.getVca(),
                patch.getLfo(),
                patch.getDelay(),
                patch.getChorusFlanger(),
                patch.getScope(),
                patch.getStepModulator()
        );

        // SynthCommon wijzigingen pushen naar de SVG UI via de bridge listener
        this.bridge.setCommonListener();

        // Realtime audio-engine: draait continu op zijn eigen thread zodra de
        // patch klaarstaat, los van of index.xhtml al geladen is.
        this.audioEngine = new AudioEngine(this.patch);
        this.audioEngine.startAudio();

        webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                attachBridge();
            }
        });
    }

    /** Maakt één patch aan en legt de interne koppelingen tussen de blocks. */
    private SynthPatch buildPatch() {
        SynthPatch p = new SynthPatch();

        // SynthCommon stuurt Trigger In door naar LFO/VCF/VCA (zie setTriggerIn).
        p.getCommon().setLfo(p.getLfo());
        p.getCommon().setVcf(p.getVcf());
        p.getCommon().setVca(p.getVca());

        // VCO gebruikt de LFO voor vibrato/PWM en SynthCommon voor de noteNumber.
        p.getVco().setLfo(p.getLfo());
        p.getVco().setCommon(p.getCommon());

        return p;
    }

    /** Zet de bridge als window.bridge op de huidige pagina. */
    private void attachBridge() {
        Object window = webEngine.executeScript("window");
        if (window instanceof JSObject) {
            ((JSObject) window).setMember("bridge", bridge);
        } else {
            System.err.println("Kon window.bridge niet zetten: onverwacht objecttype " + window);
        }
    }

    public SynthWebBridge getBridge() {
        return bridge;
    }

    public SynthPatch getPatch() {
        return patch;
    }

    public AudioEngine getAudioEngine() {
        return audioEngine;
    }
}
