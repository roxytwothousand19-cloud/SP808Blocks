# ScopeBlock — technische toelichting

Dit document beschrijft hoe `ScopeBlock.java` de oscilloscoop in het
rechterpaneel voedt: waar de samples vandaan komen, hoe ze worden
vastgelegd zonder de realtime audio-thread te vertragen, en hoe daar één
kant-en-klare SVG-padstring uit ontstaat. Je wordt verondersteld bekend te
zijn met discrete signalen en samplerate, maar niet met scoop-specifieke
technieken zoals *triggering*.

## 1. Context: wat laat de scoop zien?

Een fysieke oscilloscoop tekent spanning tegen tijd. Hier is dat
analoog: `ScopeBlock` legt een venster van opeenvolgende samples vast van
één zelf te kiezen punt in de DSP-keten, en levert dat venster als een
kant-en-klare SVG `<path>`-string (`M x,y L x,y ...`) op, klaar om direct
op het `d`-attribuut van `svg/oscilloscope.svg` te zetten. Alle
tijdrekenen, uitlijning en coördinatentransformatie gebeurt in Java — de
pagina hoeft alleen de string op te vragen en te tekenen (zie §7).

## 2. Het aftappunt: één instelbare plek in de keten

`AudioEngine.run()` bouwt de signaalketen op: VCO → VCF → VCA → Delay →
Cho/Fln. Na elke stap staat een korte, voorwaardelijke aanroep:

```java
float vcoOut = vco.generate();
if (scope.getSource() == SynthEnums.ScopeSource.VCO) scope.captureSample(vcoOut);

vcf.setOsc1Sample(vcoOut);
float sample = vcf.process(0f);
if (scope.getSource() == SynthEnums.ScopeSource.VCF) scope.captureSample(sample);
// ... zelfde patroon voor VCA, Delay, Cho/Fln
```

`ScopeSource` is een gewone `volatile`-enum (zie `SynthEnums.ScopeSource`),
door de bridge instelbaar via de vijf tabs bovenin `oscilloscope.svg`
(`bridge.getScope().setSource('VCF')`, enzovoort — zelfde String-naar-enum
patroon als elders, zie `SynthEnums.fromLabel(...)`). Er wordt dus altijd
maar één van de vijf punten daadwerkelijk vastgelegd; de vier `if`-checks
die *niet* matchen kosten een triviale vergelijking, geen berekening. Dat
is een bewuste keuze: alle vijf punten *tegelijk* vastleggen zou vier keer
zoveel padstrings (§5) moeten opbouwen die niemand op dat moment bekijkt —
pure overhead op de meest tijdkritische thread in de applicatie.

## 3. Vastleggen zonder de audio-thread te vertragen: de ringbuffer

`captureSample(value)` schrijft naar een circulaire buffer, exact hetzelfde
grondprincipe als de delay-lijn in `DelayBlock` (zie de Delay/Cho-Fln
README, §2):

```java
ring[writeIndex] = value;
writeIndex = (writeIndex + 1) % RING_SIZE;
totalWritten++;
```

Het verschil met een delay-lijn is dat hier nooit wordt *teruggelezen*
vanaf de audio-thread — alleen weggeschreven. Het teruglezen (`getPathData()`,
§4-§5) gebeurt op de FX-thread, op verzoek van de pagina.

**Bewuste keuze: geen locking tussen de twee threads.** `writeIndex` en
`totalWritten` zijn `volatile` (zodat de FX-thread altijd de laatste stand
ziet), maar de `ring`-array zelf is een gewone array zonder synchronisatie.
Zou je hier wél op vergrendelen, dan zou de audio-thread — die binnen een
vaste tijdsbudget per sample moet blijven (zie de bufferdiscussie in
`AudioEngine`) — soms moeten wachten op een FX-thread die net een lange
padstring aan het opbouwen is. Dat risico (een gemiste deadline, dus een
hoorbare *glitch* in het geluid) weegt niet op tegen wat er zonder locking
mis kan gaan: in het slechtste geval leest de FX-thread een sample die
`captureSample()` net aan het overschrijven is, en krijg je één rafelig
punt in de golfvorm. Dat is visueel onopvallend en zeker geen crash of
vastloper — een verantwoorde *lock-free* afweging.

## 4. Uitlijnen op het beeld: zero-crossing als goedkope "trigger"

### Het probleem

Zonder verdere maatregel zou je elk frame gewoon de laatste `N` samples
tonen. Voor een periodiek signaal geeft dat een golfvorm die er *elk frame
anders* uitziet: het venster begint namelijk telkens op een willekeurig
punt in de cyclus, dus de golf lijkt continu heen en weer te "schuiven" —
onbruikbaar om naar te kijken.

### De oplossing: hetzelfde principe als een echte scoop

Een fysieke oscilloscoop lost dit op met **triggering**: hij begint pas te
tekenen zodra het signaal een vaste voorwaarde passeert (bijvoorbeeld: van
negatief naar positief gaat), zodat opeenvolgende beelden altijd op
dezelfde fase beginnen en het beeld stilstaat. `findRisingZeroCrossing(...)`
implementeert exact dat idee, maar dan met terugkijken in een al gevulde
buffer in plaats van vooruit wachten:

```java
for (int back = windowSamples; back <= maxLookback; back++) {
    int idx     = (latestIndex - back + RING_SIZE) % RING_SIZE;
    int prevIdx = (idx - 1 + RING_SIZE) % RING_SIZE;
    if (ring[prevIdx] < 0f && ring[idx] >= 0f) return back;
}
```

Vanaf de meest recente sample wordt teruggezocht naar het dichtstbijzijnde
punt waar de vorige sample negatief was en de huidige niet-negatief — een
**stijgende nuldoorgang**. Dat punt wordt het beginpunt van het venster.
Zolang het signaal in de tussentijd niet drastisch van vorm verandert,
levert dit frame na frame een stabiel, stilstaand beeld op, zonder dat er
ooit hoeft te worden gewacht (in tegenstelling tot een echte hardware-
trigger, die soms letterlijk stilvalt tot de voorwaarde optreedt — hier
is dat niet nodig omdat de data al in de ringbuffer staat).

**Als er geen nuldoorgang gevonden wordt** (bijvoorbeeld bij stilte, of een
signaal dat toevallig nooit onder nul komt binnen het doorzochte bereik),
valt de functie terug op `windowSamples` — gewoon het laatste venster,
niet uitgelijnd. Een af en toe niet-perfect-stilstaand beeld is een veel
kleiner probleem dan een scoop die bevriest omdat er geen match is.

## 5. Van samples naar SVG-coördinaten

### Downsampling

Het venster kan, afhankelijk van de samplerate, duizenden samples bevatten
(zie §6), terwijl de `viewBox` van `oscilloscope.svg` maar 400 eenheden
breed is. Meer punten dan pixels tekenen voegt geen zichtbare precisie toe
en maakt de padstring nodeloos lang (meer bridge-overhead, meer parsewerk
in de pagina). Vandaar een vaste stapgrootte:

```java
int stride     = Math.max(1, windowSamples / TARGET_POINTS);   // TARGET_POINTS = 400
int pointCount = Math.max(1, windowSamples / stride);
```

### Coördinatentransformatie

Elk gekozen samplepunt `(p, value)` wordt lineair afgebeeld op SVG-
coördinaten:

```
x(p)     = p · xStep,                    xStep = SVG_WIDTH / (pointCount − 1)
y(value) = centerY − value · halfPlotHeight
```

met `value` geclampt op `[−1, 1]` (een garantie tegen een uit-de-band-
lopende samplewaarde die de golfvorm buiten het zichtbare gebied zou
tekenen) en `centerY = PLOT_TOP + halfPlotHeight`. Die laatste term is
geen toeval: `oscilloscope.svg` heeft een 16 px hoge tabstrip bovenin
(zie §6 in die SVG resp. de `PLOT_TOP`-constante), dus de nullijn van de
golfvorm moet verticaal gecentreerd staan in het overblijvende gebied
(y: 16..200), niet in de volle hoogte van de `viewBox` — anders zou de
golf gedeeltelijk achter de tabs verdwijnen.

### De padstring zelf

```java
sb.append(p == 0 ? 'M' : 'L').append(' ')
  .append(round2(x)).append(',').append(round2(y)).append(' ');
```

Het eerste punt krijgt SVG's "move to" (`M`), elk volgend punt een "line
to" (`L`) — samen vormen ze één doorlopende polylijn. Afronden op twee
decimalen (`round2`) is puur om de string compact te houden; het voegt
geen zichtbare afronding toe op een canvas van 400×184 pixels.

## 6. Weergavevenster: waarom een vast venster van 50 ms

De pianorol bestrijkt MIDI-noot 24 (C1, periode ≈ 30,6 ms) tot en met 83
(B5, periode ≈ 1,0 ms) — een periodeverhouding van ruim 30× over het
klavier. Een venster dat perfect bij élke noot past bestaat dus niet: te
kort en de laagste noten passen niet eens in één cyclus, te lang en de
hoogste noten tonen tientallen nauwelijks te onderscheiden cycli. 50 ms is
gekozen als compromis — ruim boven de laagste periode (dus altijd minstens
een volledige laagste cyclus zichtbaar) en nog steeds overzichtelijk voor
hoge noten. Dit is een **vaste** constante (`WINDOW_MS`), nog niet
gekoppeld aan de daadwerkelijk gespeelde noot — een bewuste vereenvoudiging
voor deze versie, zie §8.

## 7. Van Java naar de pagina: pull in plaats van push

`oscilloscope.svg` bevat een kleine inline `requestAnimationFrame`-lus
(géén los `.js`-bestand, conform de architectuurkeuze van dit project) die
elke beeldverversing `bridge.getScope().getPathData()` opvraagt en op het
`<path>`-element zet. Dat is bewust een **pull** vanuit JS, geen **push**
vanuit Java:

- De audio-thread produceert samples op de samplerate (bijvoorbeeld 32 000
  per seconde) — veel sneller dan een scherm ooit kan tonen (~60 Hz).
  Zou Java bij elke sample (of zelfs elk audio-buffer) een `executeScript`-
  aanroep naar de pagina pushen, dan zou dat honderden onnodige FX-thread-
  aanroepen per seconde betekenen.
- Belangrijker nog: `getPathData()` bouwt een nieuw `String`-object en een
  `StringBuilder` (zie §5). Dat op audiotempo doen zou precies het soort
  allocatiepiek op de hot path zijn dat elders al is besproken als risico
  voor GC-pauzes. Door het bouwen van de padstring te laten gebeuren op
  *verzoek van de FX-thread* (die toch al aan zijn eigen, veel lagere
  tempo — 60 Hz — vastzit), blijft die allocatie beperkt tot een tempo
  waar een korte GC-pauze nooit hoorbaar is.

De pagina bepaalt dus zelf haar tekentempo; Java hoeft nergens op te
wachten of iets te plannen.

## 8. Ontwerpkeuzes & aannames

| Aanname | Gekozen waarde | Motivatie |
|---|---|---|
| Ringbuffergrootte | 8192 samples | Ruim boven het grootste venster (§6) bij elke gebruikte samplerate, met marge voor de terugzoekende nuldoorgang (§4) |
| Punten per pad | 400 | Komt overeen met de breedte van de `viewBox`; meer voegt geen zichtbare precisie toe (§5) |
| Weergavevenster | 50 ms (vast) | Compromis tussen de langzaamste (C1) en snelste (B5) noot op het klavier (§6) |
| Synchronisatie | geen (lock-free) | Een enkel rafelig punt bij een racete lezing weegt niet op tegen het risico van een gemiste audio-deadline (§3) |
| Update-mechanisme | pull via `requestAnimationFrame` | Ontkoppelt het (hoge) audiotempo van het (lage) schermtempo, voorkomt allocatiepieken op de audio-thread (§7) |

## 9. Bekende beperkingen

- **Eén bron tegelijk.** Er is precies één `ScopeSource` actief; het
  vergelijken van meerdere blokken naast elkaar (bijvoorbeeld VCO vóór en
  ná het filter) is bewust uitgesteld naar een latere uitbreiding, omdat
  dat een *gedeeld* uitlijnpunt over meerdere sporen vereist in plaats van
  de huidige, per-bron onafhankelijke zero-crossing-zoektocht.
- **Vast venster, niet noot-afhankelijk.** Zie §6 — 50 ms is een
  compromis, geen per-noot optimum.
- **Geen anti-aliasing op de polylijn.** Bij een sterk downgesampled hoge
  noot (weinig samples per cyclus binnen het venster) kan de golfvorm
  hoekiger ogen dan het werkelijke signaal; dit is voor een visuele
  weergave niet storend.
