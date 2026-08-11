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

    @Override
    public void start(Stage stage) {
        // 1. Initialiseer de browser-componenten
        this.webView = new WebView();
        this.webEngine = webView.getEngine();

        // 2. Laad het XHTML-bestand veilig in via de ClassLoader 
        // Dit is in Java DE standaardmanier (werkt ook als je er later een .jar van maakt)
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

        // 3. Toon het venster
        Scene scene = new Scene(webView, 1200, 800);
        stage.setTitle("SP-808 Synthesizer Engine");
        stage.setScene(scene);
        stage.show();
    }
    
    // Optioneel: Handig om later vanuit je backend de engine op te vragen
    public WebEngine getWebEngine() {
        return this.webEngine;
    }
}
