package pkg808blocks.processing;

public interface SynthCommonListener {
    void onTriggerInChanged(boolean value);
    void onNoteNumberChanged(int value);
    void onVelocityChanged(int value);
    void onPortamentoSwChanged(boolean value);
    void onPortamentoTimeChanged(int value);
    void onBendRangeChanged(int value);
    void onModulationOsc1Changed(int value);
    void onModulationOsc2Changed(int value);
    void onModulationVcfChanged(int value);
    void onModulationVcaChanged(int value);
}
