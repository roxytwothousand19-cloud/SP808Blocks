package pkg808blocks.processing;

public class SynthCommon {

    private volatile boolean triggerIn = false;
    private volatile int velocity = 64;       // 0..127
    private volatile int noteNumber = 60;     // C-1 (0) .. G9 (127)
    private volatile boolean portamento = false;
    private volatile int portamentoTime = 0;  // 0..100
    private volatile int bendRange = 2;       // 0..12 halfnoten

    // Modulation Control: offset -100..100 dat wordt op- of afgeteld van de
    // reeds ingestelde parameterwaarden bij ontvangst van een MIDI Control
    // Change (modulation) bericht.
    private volatile int osc1Mod = 0; // OSC1 (Vibrato)
    private volatile int osc2Mod = 0; // OSC2 (Vibrato)
    private volatile int vcfMod = 0;  // VCF (Wah, Growl)
    private volatile int vcaMod = 0;  // VCA (Tremolo)

    private SynthCommonListener listener;

    // Gekoppelde blocks binnen dezelfde synth-voice, aangestuurd door Trigger In.
    private LfoBlock lfo;
    private VcfBlock vcf;
    private VcaBlock vca;

    // Valideert of parameters binnen het SP-808 bereik vallen
    public boolean isValid() {
        return velocity >= 0 && velocity <= 127 &&
               noteNumber >= 0 && noteNumber <= 127 &&
               portamentoTime >= 0 && portamentoTime <= 100 &&
               bendRange >= 0 && bendRange <= 12 &&
               isModulationValid(osc1Mod) &&
               isModulationValid(osc2Mod) &&
               isModulationValid(vcfMod) &&
               isModulationValid(vcaMod);
    }

    private boolean isModulationValid(int mod) {
        return mod >= -100 && mod <= 100;
    }

    public void setTriggerIn(boolean triggerIn) {
        // 1. Stijgende flank: Note On (OFF -> ON)
        if (triggerIn && !this.triggerIn) {
            if (this.lfo != null) this.lfo.trigger();                                 // Restart LFO / Fade Time
            if (this.vcf != null) this.vcf.triggerOn(this.velocity, this.noteNumber); // Start Filter ADSR Envelope
            if (this.vca != null) this.vca.triggerOn(this.velocity);                  // Start Volume ADSR Envelope
        }
        // 2. Dalende flank: Note Off (ON -> OFF)
        else if (!triggerIn && this.triggerIn) {
            if (this.vcf != null) this.vcf.triggerOff();  // Filter Envelope to Release
            if (this.vca != null) this.vca.triggerOff();  // Volume Envelope to Release
        }

        this.triggerIn = triggerIn;
        if (listener != null) listener.onTriggerInChanged(triggerIn);
    }

    // Getters en Setters...

    public boolean isTriggerIn() {
        return triggerIn;
    }

    public int getVelocity() {
        return velocity;
    }

    public void setVelocity(int velocity) {
        velocity = clamp(velocity, 0, 127);
        if (this.velocity != velocity) {
            this.velocity = velocity;
            if (listener != null) listener.onVelocityChanged(velocity);
        }
    }

    public int getNoteNumber() {
        return noteNumber;
    }

    public void setNoteNumber(int noteNumber) {
        noteNumber = clamp(noteNumber, 0, 127);
        if (this.noteNumber != noteNumber) {
            this.noteNumber = noteNumber;
            if (listener != null) listener.onNoteNumberChanged(noteNumber);
        }
    }

    public boolean isPortamentoSw() {
        return portamento;
    }

    public void setPortamentoSw(boolean portamento) {
        if (this.portamento != portamento) {
            this.portamento = portamento;
            if (listener != null) listener.onPortamentoSwChanged(portamento);
        }
    }

    public int getPortamentoTime() {
        return portamentoTime;
    }

    public void setPortamentoTime(int portamentoTime) {
        portamentoTime = clamp(portamentoTime, 0, 100);
        if (this.portamentoTime != portamentoTime) {
            this.portamentoTime = portamentoTime;
            if (listener != null) listener.onPortamentoTimeChanged(portamentoTime);
        }
    }

    public int getBendRange() {
        return bendRange;
    }

    public void setBendRange(int bendRange) {
        bendRange = clamp(bendRange, 0, 12);
        if (this.bendRange != bendRange) {
            this.bendRange = bendRange;
            if (listener != null) listener.onBendRangeChanged(bendRange);
        }
    }

    public int getModulationOsc1() {
        return osc1Mod;
    }

    public void setModulationOsc1(int osc1Mod) {
        osc1Mod = clamp(osc1Mod, -100, 100);
        if (this.osc1Mod != osc1Mod) {
            this.osc1Mod = osc1Mod;
            if (listener != null) listener.onModulationOsc1Changed(osc1Mod);
        }
    }

    public int getModulationOsc2() {
        return osc2Mod;
    }

    public void setModulationOsc2(int osc2Mod) {
        osc2Mod = clamp(osc2Mod, -100, 100);
        if (this.osc2Mod != osc2Mod) {
            this.osc2Mod = osc2Mod;
            if (listener != null) listener.onModulationOsc2Changed(osc2Mod);
        }
    }

    public int getModulationVcf() {
        return vcfMod;
    }

    public void setModulationVcf(int vcfMod) {
        vcfMod = clamp(vcfMod, -100, 100);
        if (this.vcfMod != vcfMod) {
            this.vcfMod = vcfMod;
            if (listener != null) listener.onModulationVcfChanged(vcfMod);
        }
    }

    public int getModulationVca() {
        return vcaMod;
    }

    public void setModulationVca(int vcaMod) {
        vcaMod = clamp(vcaMod, -100, 100);
        if (this.vcaMod != vcaMod) {
            this.vcaMod = vcaMod;
            if (listener != null) listener.onModulationVcaChanged(vcaMod);
        }
    }

    public LfoBlock getLfo() {
        return lfo;
    }

    public void setLfo(LfoBlock lfo) {
        this.lfo = lfo;
    }

    public VcfBlock getVcf() {
        return vcf;
    }

    public void setVcf(VcfBlock vcf) {
        this.vcf = vcf;
    }

    public VcaBlock getVca() {
        return vca;
    }

    public void setVca(VcaBlock vca) {
        this.vca = vca;
    }

    public SynthCommonListener getListener() {
        return listener;
    }

    public void setListener(SynthCommonListener listener) {
        this.listener = listener;
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}