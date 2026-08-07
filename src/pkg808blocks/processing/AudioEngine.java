package pkg808blocks.processing;

import javax.sound.sampled.SourceDataLine;
import java.lang.*;


public class AudioEngine implements Runnable {
    private SourceDataLine audioLine;
    private SynthPatch activePatch;
    private boolean isRunning = false;

    public void startAudio() {
        isRunning = true;
        new Thread(this).start(); // Start de realtime audiothread
    }

    @Override
    public void run() {
        float[] buffer = new float[256]; // Buffer voor 256 samples
        byte[] byteBuffer = new byte[buffer.length * 2]; // 16-bit audio

        while (isRunning) {
            // Vul de buffer sample voor sample
            for (int i = 0; i < buffer.length; i++) {
                // 1. Modulatie stap (LFO & ADSR)
                float lfoVal = activePatch.getLfo().getNextValue();
                
                // 2. Audio genereren en bewerken volgens de flow
                float sample = activePatch.getVco().getNextSample(lfoVal);
                sample = activePatch.getVcf().process(sample);
                sample = activePatch.getVca().process(sample);
                sample = activePatch.getDelay().process(sample);

                buffer[i] = sample;
            }

            // Convert float (-1.0 tot 1.0) naar 16-bit PCM bytes en stuur naar de hardware
            floatToBytePCM(buffer, byteBuffer);
            audioLine.write(byteBuffer, 0, byteBuffer.length); 
        }
    }
}