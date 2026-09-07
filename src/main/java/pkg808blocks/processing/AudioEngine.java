package pkg808blocks.processing;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Realtime audio-engine: draait de DSP-keten van de actieve {@link SynthPatch}
 * op een eigen thread en schrijft de resulterende samples naar de geluidskaart.
 *
 * VcoBlock.generate() levert zelf al een samengevoegde golfvorm
 * (OSC1+OSC2+Noise+RingMod, zie VcoBlock), dus die zetten we op het
 * OSC1-kanaal van de VCF-mixer ({@link VcfBlock#setOsc1Sample(float)}). Met
 * de standaard mixerinstelling (osc1Level=100, extInLevel=0) is dat meteen
 * hoorbaar, zonder dat er nog los aan de mixerknoppen gedraaid hoeft te
 * worden.
 *
 * De {@link StepModulatorBlock} genereert zelf geen audio-sample; hij telt
 * per sample zijn eigen stap-klok af (StepModulatorBlock#tick()) en zijn
 * twee stuurwaarden StM1/StM2 worden hier — MVP-routing, zie
 * README_StepMod.md in dit package — vast doorgezet naar VcfBlock's Cutoff
 * en Resonance, precies het manual-voorbeeld "MASTER FILTER/ISOLATOR".
 *
 * Threading: alle parameter-velden in de VcoBlock/VcfBlock/VcaBlock/...
 * modules zijn volatile (zie SynthWebBridge's threading-contract), dus deze
 * loop leest altijd de laatste waarde die vanaf de FX-thread is gezet.
 */
public class AudioEngine implements Runnable {

    private static final float SAMPLE_RATE = 32000f;
    private static final int BUFFER_SAMPLES = 256;

    private final SynthPatch activePatch;
    private SourceDataLine audioLine;
    private volatile boolean isRunning = false;

    public AudioEngine(SynthPatch activePatch) {
        this.activePatch = activePatch;
    }

    public void startAudio() {
        if (isRunning) {
            return; // al gestart
        }
        try {
            // 16-bit, mono, signed, little-endian
            AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
            audioLine = AudioSystem.getSourceDataLine(format);
            // Expliciete, kleine buffergrootte: zonder dit kiest het systeem
            // zelf een (vaak ruime) buffer, en omdat onze loop zo snel als de
            // CPU toelaat schrijft, wordt die meteen helemaal volgeschreven —
            // met een merkbare opstartvertraging tot gevolg, want alles wat
            // je daarna speelt komt achteraan die wachtrij terecht. 2048
            // samples (~46 ms) geeft ruim voldoende marge tegen onderbrekingen
            // zonder veel latency toe te voegen.
            int bufferSizeBytes = 512 * 2; // 2048 samples * 2 bytes (16-bit)
            audioLine.open(format, bufferSizeBytes);
            audioLine.start();
        } catch (LineUnavailableException e) {
            System.err.println("AudioEngine: kon de audio-lijn niet openen: " + e.getMessage());
            return;
        }

        isRunning = true;
        Thread audioThread = new Thread(this, "sp808-audio-thread");
        audioThread.setDaemon(true);
        audioThread.start();
    }

    public void stopAudio() {
        isRunning = false;
    }

    @Override
    public void run() {
        float[] buffer = new float[BUFFER_SAMPLES];
        byte[] byteBuffer = new byte[buffer.length * 2]; // 16-bit audio = 2 bytes per sample

        VcoBlock vco = activePatch.getVco();
        VcfBlock vcf = activePatch.getVcf();
        VcaBlock vca = activePatch.getVca();
        DelayBlock delay = activePatch.getDelay();
        ChorusFlangerBlock chofln = activePatch.getChorusFlanger();
        ScopeBlock scope = activePatch.getScope();
        scope.setSampleRate(SAMPLE_RATE);
        StepModulatorBlock stepMod = activePatch.getStepModulator();
        stepMod.setSampleRate(SAMPLE_RATE);

        try {
            while (isRunning) {
                for (int i = 0; i < buffer.length; i++) {
                    // Step Modulator: telt zijn eigen stap-klok op sample-niveau af
                    // (zie StepModulatorBlock#tick(), zelfde patroon als LFO's
                    // fase-ophoging in generate()) en levert twee stuurwaarden
                    // (StM1/StM2, elk 0..127). MVP-routing, exact het manual-
                    // voorbeeld "MASTER FILTER/ISOLATOR" (p.156): StM1 -> Filter
                    // CutoffFreq, StM2 -> Filter Resonance (beide VcfBlock-velden
                    // lopen 0..100, vandaar de schaling). Vrij kiesbare CTL-routing
                    // is toekomstig werk, zie README_StepMod.md.
                    stepMod.tick();
                    vcf.setCutoff(scaleStepValueToPercent(stepMod.getCurrentValueA()));
                    vcf.setResonance(scaleStepValueToPercent(stepMod.getCurrentValueB()));

                    // VcoBlock haalt zijn LFO-waarde voor vibrato/PWM al zelf op
                    // via zijn eigen lfo-referentie (zie SynthDomController.
                    // buildPatch()); een aparte LFO-stap hier is dus niet nodig.
                    float vcoOut = vco.generate();
                    if (scope.getSource() == SynthEnums.ScopeSource.VCO) scope.captureSample(vcoOut);

                    vcf.setOsc1Sample(vcoOut);
                    float sample = vcf.process(0f); // 0f = geen ExtIn-signaal
                    if (scope.getSource() == SynthEnums.ScopeSource.VCF) scope.captureSample(sample);

                    sample = vca.process(sample);
                    if (scope.getSource() == SynthEnums.ScopeSource.VCA) scope.captureSample(sample);

                    sample = delay.process(sample);
                    if (scope.getSource() == SynthEnums.ScopeSource.DELAY) scope.captureSample(sample);

                    sample = chofln.process(sample);
                    if (scope.getSource() == SynthEnums.ScopeSource.CHOFLN) scope.captureSample(sample);

                    // Laatste vangnet: laat nooit een Infinity/NaN doorlekken
                    // naar de geluidskaart of de scope-buffer.
                    buffer[i] = Float.isFinite(sample) ? sample : 0f;
                }

                floatToBytePCM(buffer, byteBuffer);
                audioLine.write(byteBuffer, 0, byteBuffer.length);
            }
        } catch (RuntimeException e) {
            // Zonder deze catch zou een fout in de DSP-keten (bv. een
            // NullPointerException of index-fout) de audio-thread stil laten
            // sterven: de rest van de app draait door, maar het geluid valt
            // weg en de finally hieronder zou nooit lopen.
            System.err.println("AudioEngine: fout in de audio-loop: " + e);
            e.printStackTrace();
        } finally {
            isRunning = false;
            audioLine.stop();
            audioLine.close();
        }
    }

    /** Schaalt een Step Modulator-waarde (0..127) naar het 0..100-bereik van VcfBlock's cutoff/resonance. */
    private static int scaleStepValueToPercent(int stepValue0to127) {
        return Math.round(stepValue0to127 * 100f / 127f);
    }

    /** Zet float-samples (-1.0..1.0) om naar 16-bit signed little-endian PCM. */
    private static void floatToBytePCM(float[] floatBuffer, byte[] byteBuffer) {
        for (int i = 0; i < floatBuffer.length; i++) {
            float clamped = Math.max(-1f, Math.min(1f, floatBuffer[i]));
            short sample = (short) (clamped * Short.MAX_VALUE);
            byteBuffer[i * 2] = (byte) (sample & 0xFF);
            byteBuffer[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
        }
    }
}
