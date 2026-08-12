package pkg808blocks.gui;

import javafx.scene.web.WebEngine;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import javax.xml.xpath.XPathExpressionException;

/**
 * Universele Java-brug om de XHTML DOM-nodes direct vanuit de Java Synthesizer Engine
 * te manipuleren met behulp van pure XPath-expressies.
 */
public class SynthWebBridge {

    private final WebEngine webEngine;
    private final XPath xpath;

    /**
     * Instantieer de brug met de actieve JavaFX WebEngine.
     * @param webEngine De engine van de WebView component.
     */
    public SynthWebBridge(WebEngine webEngine) {
        this.webEngine = webEngine;
        // Initialiseer de native Java XPath engine
        this.xpath = XPathFactory.newInstance().newXPath();
    }

    /**
     * De universele methode om ELK attribuut van ELKE HTML/SVG node direct aan te passen.
     * 
     * @param xpathExpression De XPath-route naar het element (bijv. "//path[@id='wave-path']")
     * @param attributeName   Het aan te passen attribuut (bijv. "d", "class", "fill", "style")
     * @param newValue        De nieuwe waarde (bijv. de vector-data, kleur, of klasse-naam)
     */
    public synchronized void updateElement(String xpathExpression, String attributeName, String newValue) {
        // Haal het live XHTML document rechtstreeks uit de WebEngine
        Document doc = webEngine.getDocument();
        
        if (doc == null) {
            System.err.println("[SynthBridge] Fout: XHTML Document is nog niet geladen.");
            return;
        }

        try {
            // Evalueer de XPath-expressie direct op de Java-DOM boom
            Element element = (Element) xpath.evaluate(xpathExpression, doc, XPathConstants.NODE);

            if (element != null) {
                // Manipuleer de node direct. De WebView hertekent dit realtime in de UI!
                element.setAttribute(attributeName, newValue);
            } else {
                System.err.println("[SynthBridge] Waarschuwing: Element niet gevonden voor XPath: " + xpathExpression);
            }

        } catch (XPathExpressionException e) {
            System.err.println("[SynthBridge] XPath Evaluatiefout voor expressie '" + xpathExpression + "': " + e.getMessage());
        }
    }
}
