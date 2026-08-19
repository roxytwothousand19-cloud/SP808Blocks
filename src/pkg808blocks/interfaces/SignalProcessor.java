package pkg808blocks.interfaces;

/**
 * VCO en LFO zijn generators — ze hebben geen audio-input nodig, ze produceren een sample.
 * VCF, VCA, Delay en Chorus/Flanger zijn processors — ze transformeren een binnenkomende sample.
 */
public interface SignalProcessor {
    float process(float input); // transformeert een binnenkomende sample
}