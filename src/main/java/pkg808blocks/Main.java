package pkg808blocks;

import javafx.application.Application;
import pkg808blocks.gui.SynthMain;

public class Main {
    public static void main(String[] args) {
        // Start audio audio-engine, midi, etc.
        System.out.println("SP-808 App start...");
        
        // Start pas daarna de grafische schil op
        Application.launch(SynthMain.class, args);
    }
}
