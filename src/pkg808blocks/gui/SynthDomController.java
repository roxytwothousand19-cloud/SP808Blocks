package pkg808blocks.gui;

import javafx.concurrent.Worker;
import javafx.scene.web.WebEngine;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.events.Event;
import org.w3c.dom.events.EventListener;
import org.w3c.dom.events.EventTarget;

public class SynthDomController {

    private final WebEngine webEngine;

    public SynthDomController(WebEngine webEngine) {
        this.webEngine = webEngine;
        initLoadListener();
    }

    /**
     * Wacht tot het XHTML document volledig geladen is door de WebEngine.
     */
    private void initLoadListener() {
        this.webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                attachDomListeners();
            }
        });
    }

    /**
     * Koppelt de W3C EventListeners aan het DOM document zodra het geladen is.
     */
    private void attachDomListeners() {
        Document doc = this.webEngine.getDocument();
        if (doc == null) {
            return;
        }

        EventTarget target = (EventTarget) doc;

        // 1. Luister naar kliks op het hele scherm
        target.addEventListener("click", new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                if (evt.getTarget() instanceof Element) {
                    Element element = (Element) evt.getTarget();
                    handleClickEvent(element);
                }
            }
        }, false);

        // 2. Luister naar veranderingen (bijv. van knoppen of sliders)
        target.addEventListener("change", new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                if (evt.getTarget() instanceof Element) {
                    Element element = (Element) evt.getTarget();
                    handleChangeEvent(element);
                }
            }
        }, false);
    }

    /**
     * Afhandeling van alle muiskliks op XHTML elementen.
     */
    private void handleClickEvent(Element element) {
        String tagName = element.getTagName();
        String elementId = element.getAttribute("id");
        String className = element.getAttribute("class");

        System.out.println("--- [GUI EVENT] Geklikt ---");
        System.out.println("Tag: " + tagName);
        if (!elementId.isEmpty()) System.out.println("ID: " + elementId);
        if (!className.isEmpty()) System.out.println("Class: " + className);

        // Voorbeeld: Actie bij het indrukken van een pianotoets
        if (className != null && className.contains("white-key")) {
            System.out.println("-> Witte toets ingedrukt!");
        } else if (className != null && className.contains("black-key")) {
            System.out.println("-> Zwarte toets ingedrukt!");
        }
    }

    /**
     * Afhandeling van alle waarden die veranderen (zoals sliders/knoppen).
     */
    private void handleChangeEvent(Element element) {
        String elementId = element.getAttribute("id");
        String value = element.getAttribute("value");

        System.out.println("--- [GUI EVENT] Waarde gewijzigd ---");
        System.out.println("Knop/Slider ID: " + elementId + " | Nieuwe waarde: " + value);
    }
}