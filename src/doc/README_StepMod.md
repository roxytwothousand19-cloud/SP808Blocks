# Step Modulator (`StepModulatorBlock`)

Virtuele recreatie van de SP-808 Step Modulator (manual hoofdstuk 11,
"Utilizing the Step Modulator"). Dit document beschrijft de aanpak, de
belangrijkste ontwerpkeuzes van Fase 1, en de routekaart naar een
volledig bedienbare Step Modulator in de GUI.

## Wat de Step Modulator doet

Een 16-staps besturingssequencer die geen audio zelf genereert, maar per
stap twee stuurwaarden (**StM1** en **StM2**) aflevert die elders aan een
parameter gekoppeld worden — bijvoorbeeld filter `CutoffFreq`/`Resonance`,
of (bij Algorithm 20 "VIRTUAL ANALOG SYNTH", wat de huidige routing is —
zie Fase 5) de noot van een ingebouwde arpeggiator-achtige synth. Daarnaast
levert hij een `Gate.T`-signaal dat `TriggerIn` aan/uit kan sturen.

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
| Value (per stap) | `int[] values` + `setValue`/`getValue` | 0–127, 16 stappen — één gedeelde reeks, zie hieronder |
| Gate.T | `GateTimeMode` + `int gateTimePercent` | `EXTN`, `%` (1–100), `LINK` |
| BPM | `StepTempoMode` + `double bpm` | `SONG`, `FIXED` (20.0–500.0) |
| Step... (nootwaarde) | `TempoSyncValue` (hergebruikt uit `SynthEnums`) | whole t/m 1/32, incl. dotted/triplet |

`TempoSyncValue` bestond al (gebruikt door LFO/Delay/Chorus-Flanger voor
tempo-sync) en past hier één-op-één: de "Step..." nootwaarde in de
manual is precies zo'n kwartnoot-relatieve duur.

### Eén waarden-reeks, twee afgeleide leesvensters

Makkelijk te missen bij een eerste lezing van de manual: er is maar
**één fysieke array van 16 waarden** ("Value1-16", zie het rekenvoorbeeld
op p.154). "StM1" en "StM2" zijn geen twee apart in te voeren reeksen —
het zijn twee leesvensters op diezelfde 16 waarden, met een andere
offset/wrap afhankelijk van series vs. parallel motion. Een eerdere
versie van dit blok had wél twee losse arrays (`valuesA`/`valuesB`), wat
bij series motion (EndStep 9-16) betekende dat een volledig ingevoerde
StM2-reeks stilzwijgend genegeerd werd — onopgemerkt tot de SVG-UI meer
dan 8 stappen liet zien en de "verdwenen" stappen zichtbaar werden. Nu is
er dus één `values`-array plus `setValue(step, v)`/`getValue(step)`, en
`getCurrentValueA()`/`getCurrentValueB()` lezen daar allebei uit.

De manual (p.154–155) beschrijft dat `EndStep` automatisch bepaalt of
StM1/StM2 twee onafhankelijke 8-staps loops zijn (**parallel**, EndStep
≤ 8) of samen één loop van tot 16 stappen (**series**, EndStep ≥ 9):

- **Parallel** (`isSeriesMotion() == false`): StM1 leest stappen
  `1..EndStep`, StM2 een eigen blok verschoven met 8: `9..(8+EndStep)` —
  uit dezelfde array. Voorbeeld uit de manual (EndStep=6) staat 1-op-1 als
  test in `StepModulatorBlockTest#endStep8OrBelowUsesParallelMotionWithStM2OffsetByEight`.
- **Series** (`isSeriesMotion() == true`): StM2 is letterlijk "Same as
  StM1" — `resolveIndexB()` valt dan samen met `resolveIndexA()`, dus
  `getCurrentValueB()` leest toevalligerwijs dezelfde array-positie, niet
  omdat er een speciaal geval voor is.

`resolveIndexA()`/`resolveIndexB()` zijn `public` (niet enkel
package-private t.b.v. tests): de SVG gebruikt ze om de StM1/StM2-
playhead-indicatoren op de juiste stap te tonen, zonder deze
indexrekenkunde in JavaScript te dupliceren.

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
  bijgewerkte waarde al gebruikt in dezelfde sample).

  > **Bijgewerkt in Fase 5** — de routing hieronder (StM1→Cutoff,
  > StM2→Resonance, letterlijk het manual-voorbeeld "MASTER
  > FILTER/ISOLATOR", p.156) was de eerste MVP-keuze, maar klopte niet met
  > de oorspronkelijke mockup van dit scherm (die al notenamen toonde).
  > De **huidige** routing is StM1→VCO-noot (met RST/TIE), StM2→Cutoff —
  > zie de Fase 5-sectie verderop voor de code en de reden.

  ```java
  // Fase 2 (vervangen in Fase 5, hieronder puur ter illustratie van de aanpak):
  stepMod.tick();
  vcf.setCutoff(scaleStepValueToPercent(stepMod.getCurrentValueA()));
  vcf.setResonance(scaleStepValueToPercent(stepMod.getCurrentValueB()));
  ```

  `VcfBlock`'s `setCutoff`/`setResonance` lopen 0–100, dus
  `scaleStepValueToPercent(...)` schaalt de Step Modulator's 0–127 daar
  lineair naartoe — dat schalingsprincipe geldt nog steeds voor StM2→Cutoff.

  Er is bewust géén wijzigingsdetectie voor StM2→Cutoff (alleen schrijven
  als de stap echt verandert) — `setCutoff` is een goedkope
  `volatile`-write, dus elke sample opnieuw zetten is verwaarloosbaar en
  houdt de loop simpel. (StM1→noot heeft in Fase 5 wél edge-detectie
  nodig gekregen — zie daar voor de reden.) Zolang de Step Modulator niet
  loopt (`isRunning() == false`) blijft `getCurrentValueA/B()` gewoon de
  laatste stap teruggeven.

  Vrij kiesbare CTL-routing (StM1/StM2 naar een door de gebruiker gekozen
  parameter, zoals de manual voor **a: PATCH**-mode beschrijft) is nog niet
  gebouwd — zie "Nog te doen" hieronder.

## Fase 3 — SVG interactief + playhead (afgerond)

`svg/stepmodulator.svg` is niet langer een statische mockup. Omdat de
UI (vlakke knoppen, verticaal-sleepbare stap-bars, een teller) niet in
het bestaande draaiknop/switch-patroon van `knob-control.js` past, kreeg
de Step Modulator een eigen script: **`jsscript/stepmod-control.js`**
(zelfde reden als waarom `oscilloscope.svg` ook geen `knob-control.js`
gebruikt).

- **Labels gecorrigeerd naar de echte routing** — de mockup zei eerst
  "ROW A: PITCH" / "ROW B: FILTER", wat niet matchte met de Fase 2-keuze
  (StM1→Cutoff, StM2→Resonance). Nu staat er "ROW A: STM1 → CUTOFF
  (0-127)" / "ROW B: STM2 → RESONANCE (0-127)", en de mockup-notenamen
  (C4, TIE, RST, …) zijn vervangen door kale 0–127-waarden — de
  notenaam-weergave hoort pas bij de VCO-koppeling (zie punt 3 hieronder).
- **16 stap-bars** (`.step-cell`, `data-row="a|b"` `data-step="1..8"`) —
  verticaal sleepbaar, net als de continue knoppen elders maar dan op
  bar-hoogte i.p.v. rotatie. Bij het laden wordt de mockup-hoogte als
  startwaarde gelezen en naar `setValueA`/`setValueB` gepusht, zodat de
  Java-state meteen klopt met wat er getekend staat (zelfde truc als
  `knob-control.js`).
- **Trig / Step Tempo / Step Note Type** — klikbare knoppen
  (`data-group`/`data-value`), highlight volgt de laatst gekozen waarde
  binnen de groep.
- **EndStep** — `▲`/`▼`-knopjes; bij wijziging wordt ook het
  `MODE:`-label (series/parallel) en `STEP LENGTH` in de parameter-overlay
  live bijgewerkt.
- **`[STEP MOD]`-knop** (`pressStepMod()`) — ontbrak volledig in de
  mockup, toegevoegd in de header. Kleurt om naar "STOP" zolang de Step
  Modulator loopt.
- **Playhead** — een driehoekje boven de actieve stap in zowel ROW A als
  ROW B, bijgewerkt via een `requestAnimationFrame`-lus die
  `getCurrentStep()`/`isRunning()` polt — exact het patroon van de
  oscilloscoop (`oscilloscope.svg` + `ScopeBlock#getPathData()`).

**Bekend, geen bug**: `index.xhtml` bedt `stepmodulator.svg` twee keer in
(linker performance-paneel én rechter controls-paneel). Elke `<object>`
krijgt een eigen geïsoleerde document-context (zie het commentaar bovenin
`knob-control.js`), dus beide instanties pollen en initialiseren
onafhankelijk van elkaar — enigszins dubbel werk, maar functioneel
onschadelijk: ze sturen dezelfde waarden naar hetzelfde Java-blok.

## Fase 4 — echte klik-interactie + 1×16-herbouw (afgerond)

Twee dingen bleken pas zichtbaar zodra er daadwerkelijk in de draaiende
app geklikt werd (niet alleen visueel gecontroleerd via screenshots):

### Inline `onclick`/`addEventListener` op SVG werkte niet — `foreignObject` wel

Alle knoppen uit Fase 3 (RUN, Trig, Step Tempo, Step Note Type, EndStep
▲/▼, de `►`-overlay-toggle) bleven dood, ook nadat inline `onclick="..."`
was vervangen door `addEventListener('click', ...)` (het patroon dat
`knob-control.js` gebruikt). Een `alert()` in de handler kwam nooit
zichtbaar door — niet omdat de handler niet liep, maar omdat JavaFX's
`WebEngine` `alert()` stil negeert zonder een `setOnAlert(...)`-handler
aan de Java-kant (die er in dit project niet is), dus die test bewees
niets. De uiteindelijke, werkende oplossing: elke knop is nu een
`<foreignObject>` met een echte HTML `<button>` erin (namespace
`http://www.w3.org/1999/xhtml`, met een `<div>`-wrapper — geen `<body>`,
die hoort alleen op document-topniveau thuis). Native HTML-knoppen
ontvangen klikken in deze WebEngine-context wél betrouwbaar. Puur
visuele/sleepbare elementen (de stap-bars, die op `pointerdown`/
`pointermove` draaien, geen `click`) bleven gewoon SVG. Zie ook de
sessie-brede memory hierover, die dit voor toekomstig werk vastlegt.

### Van 2×8 (twee arrays) naar 1×16 (één gedeelde array)

Met `EndStep=16` (de default: series motion) toonde de UI toch maar 8
stappen per rij, en de tweede rij ("ROW B") had geen zichtbaar effect
meer — precies het gevolg van de `valuesA`/`valuesB`-afwijking die
hierboven ("Eén waarden-reeks, twee afgeleide leesvensters") beschreven
staat. De SVG is herbouwd naar één rij van 16 stap-bars ("VALUE 1-16"),
dynamisch opgebouwd in JS (`buildValueRow()`) in plaats van 16x bijna-
identieke SVG met de hand uit te schrijven. Onder de rij tonen twee
kleine panelen de live afgeleide `StM1 → CUTOFF`/`StM2 → RESONANCE`-
waarden, en elke stap-cel heeft nu twee onafhankelijke playhead-
driehoekjes (`.step-playhead-a`, donker / `.step-playhead-b`, rood) die
resp. `resolveIndexA()`/`resolveIndexB()` volgen — bij parallel motion
(EndStep ≤8) staan ze op verschillende stappen, bij series motion vallen
ze samen.

## Fase 5 — StM1 → VCO-noot, met RST/TIE (afgerond)

De MVP-routing uit Fase 2 (StM1→Cutoff, StM2→Resonance) klopte niet met
de allereerste mockup van dit scherm: die toonde al notenamen (C4, E4,
G4, TIE, B3, RST, F4, C5) omdat de bedoeling steeds een **melodische**
step-sequencer was, zoals de manual's eigen hoofdvoorbeeld (p.157,
"Combining with the Virtual Analog Synthesizer"): *"By controlling
Algorithm 20 'VIRTUAL ANALOG SYNTH' with the Step Modulator, you can
perform Techno-style phrases..."*. De routing is nu: **StM1 → SynthCommon
notenummer + trigger**, **StM2 → Filter Cutoff**.

- **RST/TIE als sentinel-waarden** — `values[16]` blijft één simpele
  `int[]`, maar aanvaardt nu ook `StepModulatorBlock.REST` (-1) en
  `StepModulatorBlock.TIE` (-2) naast 0-127 (`clampValue()`'s ondergrens
  is dus `TIE`, niet 0). `noteLabelFor(int)`/`noteNumberFromLabel(String)`
  zetten dat om naar/van leesbare labels ("RST", "TIE", "C4", "D#-1", …) —
  zelfde notenaam-conventie als `SynthWebBridge#getNoteNameWithOctave`
  (C..B, octaaf = noteNumber/12 - 1), maar zonder spatie zodat het compact
  in een stap-cel past.
- **Trigger alleen bij een echte stapwisseling** — `SynthCommon#setTriggerIn`
  bleek **flank-getriggerd**: alleen een `false→true`-overgang start de
  VCF/VCA-envelope, een `true→true`-aanroep doet niets. `AudioEngine` houdt
  daarom `lastStepModStep` bij en onderneemt alleen actie zodra
  `stepMod.getCurrentStep()` daadwerkelijk verandert — anders zou de
  envelope nooit voorbij de attack-fase komen (die zou elke sample
  opnieuw starten). Bij een echte noot-stap wordt eerst expliciet
  `setTriggerIn(false)` gezet vóór `setTriggerIn(true)`, om een
  gegarandeerde stijgende flank te forceren ook als de vórige stap ook al
  een noot was (dus `triggerIn` al `true` stond). Bij **RST**:
  `setTriggerIn(false)` (stilte). Bij **TIE**: bewust niets doen — noot
  en trigger-state blijven exact zoals de vorige stap ("the gate in the
  previous step is held opened", manual p.157).
- **`VcoBlock` heeft geen aparte koppeling nodig** — `VcoBlock#generate()`
  leest `common.getNoteNumber()` al live, elke sample (zie
  `VcoBlock.java:61`), dus zodra `AudioEngine` `common.setNoteNumber(...)`
  aanroept, klinkt de nieuwe toonhoogte per direct — geen trigger nodig
  voor de pitch zelf, alleen voor de VCF/VCA-envelope en de LFO-restart.
- **StM2 → Cutoff blijft ongewijzigd van aanpak** (continu bijwerken is
  hier onschadelijk, geen edge-detectie nodig), met één toevoeging: een
  `Math.max(0, ...)`-guard, want bij series motion (EndStep >8) is
  StM2 == StM1 en kan de gedeelde array dus toevallig -1/-2 bevatten.
- **UI** — de stap-cellen tonen nu notenamen/RST/TIE (JS-`noteLabel()`,
  bewust gesynchroniseerd met `noteLabelFor` in Java) in plaats van kale
  getallen; de sleep-interactie zelf bleef ongewijzigd (nog steeds een
  simpele verticale drag, nu met ondergrens `TIE` i.p.v. 0). De
  startreeks is de originele C4/E4/G4/TIE/B3/RST/F4/C5-mockup, aangevuld
  tot 16 stappen.

## Nog te doen (Fase 6+)

1. **Gate.T → TriggerIn** — `isGateOpen()` bestaat al (Fase 1) maar wordt
   nog niet gebruikt in `AudioEngine`; de huidige trigger-logica (Fase 5)
   stuurt de gate direct via RST/TIE, zonder Gate.T's EXTN/%/LINK-nuance.
   Er is ook nog geen Gate.T-knop in de SVG (het overlay-veld toont nu
   alleen de vaste tekst "LINK", niet de echte `getGateTimeMode()`-waarde).
2. **BPM bewerken** — het BPM-label in de header is nog puur statisch
   ("120.0"); er stond nooit een knop voor in de mockup. `setBpm(double)`
   (FIXED-modus) heeft dus nog geen UI-ingang.
3. **MEAS / SngPLY** — vereist een songklok/maatteller die nu nergens in
   de codebase bestaat; de knoppen zijn al klikbaar en zetten de Java-enum
   correct, maar het gedrag zelf valt terug op REPEAT (zie Fase 1).
4. **CopyFrom** — een patch-niveau actie (kopieert alle Step
   Modulator-instellingen van een andere patch), geen verantwoordelijkheid
   van dit blok zelf.
5. **Vrij kiesbare CTL-routing** — StM1/StM2 naar een door de gebruiker
   gekozen doelparameter (in plaats van de nu vaste VCO-noot/Cutoff),
   zoals de manual voor **a: PATCH**-mode beschrijft (p.156).
6. **Velocity per stap** — de manual koppelt in het p.157-voorbeeld alleen
   NoteNumber aan StM1; een eventuele Velocity-koppeling (StM2, of een
   derde signaal) is niet gebouwd.

## Threading-contract

Zelfde regels als de rest van `processing/*`: parameters die vanaf de
FX-thread (SVG-bridge) gezet worden en vanaf de audio-thread (`tick()`)
gelezen worden, zijn `volatile`. Enum-setters komen in paren
(`setXyzEnum(EnumType)` + `setXyz(String label)`) — nooit gelijknamig
overloaded, om de reden die `LfoBlock#setWaveformEnum` documenteert:
JavaFX's Java↔JS-brug kan bij twee gelijknamige overloads stil op `null`
uitkomen in plaats van een exception te geven.
