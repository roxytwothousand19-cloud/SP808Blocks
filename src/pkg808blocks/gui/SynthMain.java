package pkg808blocks.gui;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import java.net.URL;

public class SynthMain extends Application {

    private WebView webView;
    private WebEngine webEngine;
    private SynthDomController domController; // Referentie naar de losse logica-controller

    @Override
    public void start(Stage stage) {
        // 1. Initialiseer de browser-componenten
        this.webView = new WebView();
        this.webEngine = webView.getEngine();

        // 2. Koppel de losse DOM Controller. Deze bouwt de synth-blocks op en
        // registreert zelf een LoadWorker-listener die de bridge zet zodra
        // index.xhtml succesvol geladen is — dus vóór webEngine.load(...)
        // aanmaken, zodat die listener niets kan missen.
        this.domController = new SynthDomController(this.webEngine);

        // 3. Laad het XHTML-bestand veilig in via de ClassLoader
        try {
            URL url = getClass().getResource("index.xhtml");
            if (url != null) {
                this.webEngine.load(url.toExternalForm());
            } else {
                System.err.println("Fout: index.xhtml niet gevonden in de package map!");
            }
        } catch (Exception e) {
            System.err.println("Kon het XHTML-bestand niet laden: " + e.getMessage());
        }

        // 4. Toon het venster
        Scene scene = new Scene(webView, 1200, 800);
        stage.setTitle("SP-808 Synthesizer Engine");
        stage.setScene(scene);
        stage.show();
    }
    
    public WebEngine getWebEngine() {
        return this.webEngine;
    }

    public SynthDomController getDomController() {
        return this.domController;
    }
}