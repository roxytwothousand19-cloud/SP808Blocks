package pkg808blocks.processing;

public class SynthPatch {
    private String patchName = "Init Sound";
    private final SynthCommon common = new SynthCommon();
    private final LfoBlock lfo = new LfoBlock();
    private final VcoBlock vco = new VcoBlock();
    private final VcfBlock vcf = new VcfBlock();
    private final VcaBlock vca = new VcaBlock();
    private final DelayBlock delay = new DelayBlock();
    private final ChorusFlangerBlock chorusFlanger = new ChorusFlangerBlock();
    private final ScopeBlock scope = new ScopeBlock();
    private final StepModulatorBlock stepModulator = new StepModulatorBlock();

    // Getters voor de individuele blokken...

    public String getPatchName() {
        return patchName;
    }

    public void setPatchName(String patchName) {
        this.patchName = patchName;
    }

    public SynthCommon getCommon() {
        return common;
    }

    public LfoBlock getLfo() {
        return lfo;
    }

    public VcoBlock getVco() {
        return vco;
    }

    public VcfBlock getVcf() {
        return vcf;
    }

    public VcaBlock getVca() {
        return vca;
    }

    public DelayBlock getDelay() {
        return delay;
    }

    public ChorusFlangerBlock getChorusFlanger() {
        return chorusFlanger;
    }

    public ScopeBlock getScope() {
        return scope;
    }

    public StepModulatorBlock getStepModulator() {
        return stepModulator;
    }
}