# Step Modulator (`StepModulatorBlock`)

Virtuele recreatie van de SP-808 Step Modulator (manual hoofdstuk 11,
"Utilizing the Step Modulator"). Dit document beschrijft de aanpak, de
belangrijkste ontwerpkeuzes van Fase 1, en de routekaart naar een
volledig bedienbare Step Modulator in de GUI.

## Wat de Step Modulator doet

Een 16-staps besturingssequencer die geen audio zelf genereert, maar per
stap twee stuurwaarden (**StM1** en **StM2**, elk 0–127) aflevert die
elders aan een effect-parameter gekoppeld worden — bijvoorbeeld filter
`CutoffFreq`/`Resonance`, of (bij Algorithm 20 "VIRTUAL ANALOG SYNTH") de
noot van een ingebouwde arpeggiator-achtige synth. Daarnaast levert hij
een `Gate.T`-signaal dat `TriggerIn` aan/uit kan sturen.

Dat maakt `StepModulatorBlock` qua rol vergelijkbaar met `SynthCommon`
en `ScopeBlock`: het implementeert bewust **niet** `SignalGenerator` of
`SignalProcessor` (zie `interfaces/README.MD`) omdat het geen audio-sample
produceert of transformeert — het is een controller-block.

## Fase 1 — wat er nu staat

`StepModulatorBlock.java` bevat de kernmechaniek, volledig losstaand en
unit-testbaar (`StepModulatorBlockTest.java`, 13 tests), zonder enige
koppeling aan `SynthPatch`/`SynthWebBridge`/`AudioEngine`/SVG.

### Parameters

| Manual-term | Java | Range/waarden |
|---|---|---|
| Trig | `TrigMode` (enum, `SynthEnums`) | `1STEP`, `SINGLE`, `REPEAT`, `MEAS`, `SngPLY` |
| EndStep | `int endStep` | 1–16 |
| Value (per stap) | `int[] valuesA`, `int[] valuesB` | 0–127, 16 stappen elk |
| Gate.T | `GateTimeMode` + `int gateTimePercent` | `EXTN`, `%` (1–100), `LINK` |
| BPM | `StepTempoMode` + `double bpm` | `SONG`, `FIXED` (20.0–500.0) |
| Step... (nootwaarde) | `TempoSyncValue` (hergebruikt uit `SynthEnums`) | whole t/m 1/32, incl. dotted/triplet |

`TempoSyncValue` bestond al (gebruikt door LFO/Delay/Chorus-Flanger voor
tempo-sync) en past hier één-op-één: de "Step..." nootwaarde in de
manual is precies zo'n kwartnoot-relatieve duur.

### Series motion vs. parallel motion

De manual (p.154–155) beschrijft dat `EndStep` automatisch bepaalt of
StM1/StM2 twee onafhankelijke 8-staps loops zijn (**parallel**, EndStep
≤ 8) of samen één loop van tot 16 stappen (**series**, EndStep ≥ 9):

- **Parallel** (`isSeriesMotion() == false`): StM1 loopt door stappen
  `1..EndStep`, StM2 door een eigen blok verschoven met 8:
  `9..(8+EndStep)`. Voorbeeld uit de manual (EndStep=6) staat 1-op-1 als
  test in `StepModulatorBlockTest#endStep8OrBelowUsesParallelMotionWithStM2OffsetByEight`.
- **Series** (`isSeriesMotion() == true`): StM2 is letterlijk "Same as
  StM1" — `getCurrentValueB()` leest in dat geval uit de StM1-array, niet
  uit zijn eigen (mogelijk ongevulde) StM2-array. Dit is een bewuste
  afwijking van "zelfde index, eigen array": de manual is expliciet dat
  het dezelfde *waarde* is, niet toevallig gelijke waarden in twee
  arrays.

### Trig-gedrag

`pressStepMod()` simuleert de fysieke `[STEP MOD]`-knop en het gedrag
hangt af van `Trig` (manual p.154):

- **1STEP** — direct één stap vooruit, geen doorlopende beweging.
  `tick()` heeft in deze modus geen effect op de stap-positie.
- **SINGLE** — start een enkele doorloop; bereikt hij het einde, dan
  stopt hij vanzelf op de laatste stap. Nogmaals `pressStepMod()` tijdens
  het lopen stopt hem direct op de huidige stap.
- **REPEAT** — start een herhalende doorloop (wrap naar stap 1 bij het
  einde); nogmaals `pressStepMod()` stopt hem direct.
- **MEAS / SngPLY** — song-gebonden varianten (herstart op elke
  maatstreep, resp. meelopen met song-playback). **Nog niet
  geïmplementeerd** — er is nog geen songklok in de codebase om aan te
  haken. Ze gedragen zich voorlopig identiek aan `REPEAT` zodat
  `pressStepMod()` nooit een onbehandeld geval raakt. Zie "Nog te doen"
  hieronder.

### Timing: hoe een stap "duurt"

`tick()` is bedoeld om **één keer per audio-sample** aangeroepen te
worden — exact hetzelfde patroon als `LfoBlock#generate()`. Dat
voorkomt een tweede, zelf te bewaken thread (zie de "prevent threads
from hanging"-les in `AudioEngine`: elke extra thread is een nieuwe kans
om te blijven hangen). `computeStepLengthSamples()` zet het effectieve
tempo (songtempo of het losse `FIXED`-tempo) en de gekozen nootwaarde om
naar een aantal samples; zodra `tick()` dat aantal bereikt heeft, schuift
de stap door en telt de sample-teller weer vanaf 0.

### Gate.T

`isGateOpen()` geeft terug of `TriggerIn` nu open zou moeten staan:

- `EXTN` — deze module bemoeit zich niet met `TriggerIn`; altijd `true`
  zodat een externe bron ongehinderd blijft sturen.
- `LINK` — open zolang de Step Modulator loopt, dicht zodra hij stopt.
- `PERCENT` — per stap open gedurende `gateTimePercent`% van de
  stapduur, daarna dicht tot de volgende stap begint (het
  staccato/tenuto-diagram op manual p.158).

## Fase 2 — wiring in de architectuur (afgerond)

`StepModulatorBlock` is nu een volwaardig, aangesloten blok:

- **`SynthPatch`** — eigen instantie + `getStepModulator()`, zelfde
  patroon als elk ander blok.
- **`SynthWebBridge`** — constructor-param + veld + `getStepModulator()`,
  zodat de SVG straks via `bridge.getStepModulator().pressStepMod()` enz.
  kan aansturen (SVG-wiring zelf is Fase 3, zie hieronder).
- **`SynthDomController`** — geeft `patch.getStepModulator()` door aan de
  bridge-constructor. Geen extra interne koppeling nodig in
  `buildPatch()`: in tegenstelling tot VCO/LFO (die elkaars Java-referentie
  vasthouden) leest de Step Modulator niets van andere blokken — hij
  *stuurt* alleen.
- **`AudioEngine`** — `stepMod.setSampleRate(SAMPLE_RATE)` bij het opzetten
  van de loop, en per sample (vóór `vco.generate()`, zodat het filter de
  bijgewerkte waarde al gebruikt in dezelfde sample):

  ```java
  stepMod.tick();
  vcf.setCutoff(scaleStepValueToPercent(stepMod.getCurrentValueA()));
  vcf.setResonance(scaleStepValueToPercent(stepMod.getCurrentValueB()));
  ```

  De routing is **MVP-vast**: StM1 → Filter Cutoff, StM2 → Filter
  Resonance — letterlijk het manual-voorbeeld "MASTER FILTER/ISOLATOR"
  (p.156: *"If the internal effects are set to the b: MASTER
  FILTER/ISOLATOR, then the range is set at 0–100... StM1' set to Filter
  'CutoffFreq' and 'StM2' to Filter 'Resonance'"*). `VcfBlock`'s
  `setCutoff`/`setResonance` lopen 0–100, dus `scaleStepValueToPercent(...)`
  schaalt de Step Modulator's 0–127 daar lineair naartoe.

  Er is bewust géén wijzigingsdetectie (alleen schrijven als de stap echt
  verandert) — `setCutoff`/`setResonance` zijn goedkope `volatile`-writes,
  dus elke sample opnieuw zetten is verwaarloosbaar en houdt de loop
  simpel. Zolang de Step Modulator niet loopt (`isRunning() == false`)
  blijft `getCurrentValueA/B()` gewoon de laatste stap teruggeven — het
  filter "bevriest" dan op die waarde, wat overeenkomt met hardware-gedrag.

  Vrij kiesbare CTL-routing (StM1/StM2 naar een door de gebruiker gekozen
  parameter, zoals de manual voor **a: PATCH**-mode beschrijft) is nog niet
  gebouwd — zie "Nog te doen" hieronder.

## Nog te doen (Fase 3+)

1. **SVG-wiring** — `svg/stepmodulator.svg` is nog een **statische
   mockup zonder `data-param`-attributen**. Die moeten erbij, plus het
   laden van `jsscript/knob-control.js`, zodat `initAll()` de 16
   stapwaarden en de Trig/Gate.T/EndStep-knoppen automatisch oppikt —
   exact zoals `vco.svg` nu al werkt.
2. **Playhead-animatie** — een `requestAnimationFrame`-lus die
   `bridge.getStepModulator().getCurrentStep()` polt, naar het patroon
   van de oscilloscoop (`oscilloscope.svg` + `ScopeBlock#getPathData()`).
3. **MEAS / SngPLY** — vereist een songklok/maatteller die nu nergens in
   de codebase bestaat.
4. **RST / TIE / notenaam-mapping** — relevant zodra StM1/StM2 aan
   `VcoBlock`'s notenummer gekoppeld wordt (Algorithm 20, manual p.157):
   de waarden 0–127 worden dan vervangen door notenamen `RST`, `TIE`,
   `D-`…`G9`. Dit raakt `VcoBlock` en hoort dus in een aparte stap.
5. **CopyFrom** — een patch-niveau actie (kopieert alle Step
   Modulator-instellingen van een andere patch), geen verantwoordelijkheid
   van dit blok zelf.
6. **Vrij kiesbare CTL-routing** — StM1/StM2 naar een door de gebruiker
   gekozen doelparameter (in plaats van de nu vaste VCF cutoff/resonance),
   zoals de manual voor **a: PATCH**-mode beschrijft (p.156).
7. **Gate.T → TriggerIn** — `isGateOpen()` bestaat al (Fase 1) maar wordt
   nog nergens aangesloten op `SynthCommon.setTriggerIn(...)`; dat vraagt
   om edge-detectie (alleen *bij verandering* triggeren, niet elke sample
   opnieuw) en hoort bij de Trig/Gate.T-knoppen-wiring in Fase 3.

## Threading-contract

Zelfde regels als de rest van `processing/*`: parameters die vanaf de
FX-thread (SVG-bridge) gezet worden en vanaf de audio-thread (`tick()`)
gelezen worden, zijn `volatile`. Enum-setters komen in paren
(`setXyzEnum(EnumType)` + `setXyz(String label)`) — nooit gelijknamig
overloaded, om de reden die `LfoBlock#setWaveformEnum` documenteert:
JavaFX's Java↔JS-brug kan bij twee gelijknamige overloads stil op `null`
uitkomen in plaats van een exception te geven.
