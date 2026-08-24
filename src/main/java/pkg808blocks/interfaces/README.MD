De modules: interface, gesplitst naar hun rol in de signaalketen

Hier zit een nuttig onderscheid dat "samples verwerken" oplevert: niet elke module doet hetzelfde soort verwerking.

VCO en LFO zijn generators — ze hebben geen audio-input nodig, ze produceren een sample.
VCF, VCA, Delay en Chorus/Flanger zijn processors — ze transformeren een binnenkomende sample.

Dat vertaalt zich naar twee kleine interfaces:

java
public interface SignalGenerator {
    float generate();          // produceert de volgende sample
}

public interface SignalProcessor {
    float process(float input); // transformeert een binnenkomende sample
}