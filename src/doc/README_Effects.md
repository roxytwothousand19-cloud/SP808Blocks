# Delay & Chorus/Flanger — technische toelichting

Dit document beschrijft de werking van `DelayBlock` en `ChorusFlangerBlock`,
twee implementaties van `SignalProcessor` binnen `pkg808blocks`. Het is
geschreven op HBO-niveau: je wordt geacht bekend te zijn met discrete
signalen, sample rate en basale trigonometrie, maar niet noodzakelijk met
audio-DSP-jargon.

## 1. Architectuurcontext

```
SignalProcessor            <<interface>>
    float process(float input)
        ▲
        │ implements
   ┌─────┴──────┐
   │            │
DelayBlock   ChorusFlangerBlock
```

Beide blokken zijn *processors*: ze ontvangen precies één audio-sample per
aanroep en geven er één terug. Er is geen interne buffering van "hele
audioblokken" nodig zoals in sommige DSP-frameworks — elke aanroep van
`process()` komt overeen met één tijdstap `n` in een discreet signaal
`x[n]`. Dat is de sleutel om de rest van dit document te lezen: elke
formule hieronder is een *difference equation*, een vergelijking die de
uitvoer op tijdstip `n` uitdrukt in de invoer en eerdere buffertoestand.

## 2. Basisprincipe: de digitale delay-lijn

Een digitale delay is in de kern niets anders dan een **circulaire buffer**
(ringbuffer) van floats. Op elk tijdstip:

1. je *leest* een sample terug die `D` samples geleden is geschreven;
2. je *schrijft* de nieuwe (eventueel met feedback vermengde) sample op de
   huidige positie;
3. je schuift de schrijfwijzer één plek op (`writeIndex = (writeIndex + 1) % lengte`).

### 2.1 Van milliseconden naar samples

De gebruiker denkt in milliseconden, de buffer in samples. De omrekening is:

```
D_samples = (D_ms / 1000) * fs
```

met `fs` de sample rate (44 100 Hz in deze implementatie). Bij `fs = 44100`
komt 100 ms dus overeen met 4410 samples vertraging.

### 2.2 Waarom interpolatie nodig is

`D_samples` is zelden een geheel getal (100 ms → 4410 samples is toevallig
exact, maar 33 ms → 1455,3 samples niet). Een array kun je alleen op een
gehele index uitlezen. Als je afrondt, krijg je zachte klik- en
zoemartefacten wanneer de delaytijd verandert. De oplossing is **lineaire
interpolatie** tussen de twee omliggende gehele sample-posities:

```
readPos = writeIndex - D_samples          (mod buffergrootte)
i0      = floor(readPos)
i1      = (i0 + 1) mod lengte
frac    = readPos - i0

y = buffer[i0] * (1 - frac) + buffer[i1] * frac
```

Dit is exact de meetkundige interpretatie van interpolatie: `frac` is de
fractionele afstand tussen twee buurpunten, en `y` ligt op de rechte lijn
tussen die twee punten. Dit gebeurt in `readInterpolated(...)` in beide
klassen.

## 3. `DelayBlock`

### 3.1 Signaalpad

Per sample `x[n]`:

```
y_delay[n] = buffer[read(D[n])]                       (uitlezen, met interpolatie)
buffer[write] = x[n] + (feedback/100) * y_delay[n]      (terugschrijven met feedback)
out[n] = (dryLevel/100) * x[n] + (fxLevel/100) * y_delay[n]
```

De feedback-term is wat een delay tot een *herhalende* echo maakt: de
huidige uitlezing wordt bij de volgende invoer opgeteld voordat die wordt
weggeschreven, waardoor de echo zichzelf blijft voeden totdat hij onder de
`feedback`-factor (0–1) wegsterft. Met `feedback = 0` hoor je precies één
herhaling (conform de manual: *"When set to 0, each delayed sound is
played only once"*). Met `feedback` dicht bij 1 sterft het signaal
nauwelijks uit — vandaar dat de parameter in de praktijk hard begrensd
wordt tot 100 (i.e. coëfficiënt 1,0) en niet hoger, om instabiliteit te
voorkomen.

`dryLevel` en `fxLevel` zijn een klassieke **wet/dry mix**: een gewogen
lineaire combinatie van het onbewerkte (`dry`) en het vertraagde (`fx`,
"wet") signaal.

### 3.2 MONO- versus ALT-modus

- **MONO**: één buffer, delaytijd 1–2400 ms, rechtstreeks toepassing van
  bovenstaande vergelijkingen.
- **ALT**: de hardware alterneert de vertraagde herhalingen tussen een
  linker- en rechterkanaal (stereo ping-pong). Omdat `process(float)`
  echter een *mono* interface is — er komt maar één sample per aanroep
  binnen, niet een L/R-paar — simuleert deze implementatie ALT door de
  binnenkomende sample-stroom te **interleaven** over twee buffers
  (`bufferAlt1`, `bufferAlt2`): de ene sample gaat naar buffer 1, de
  volgende naar buffer 2, enzovoort.

  Omdat elke buffer daardoor maar de helft van de samples ontvangt, is
  zijn *effectieve* sample rate gehalveerd. Reken je met de volle `fs` uit,
  dan zou de werkelijke vertraging in de tijd twee keer zo lang uitvallen
  als ingesteld. Daarom wordt voor ALT gerekend met:

  ```
  fs_effectief = fs / 2
  D_samples    = (D_ms / 1000) * fs_effectief
  ```

  Dit is een bewuste ontwerpkeuze om binnen de gegeven mono-interface toch
  een correcte tijdsduur te garanderen; in een echte stereo-pijplijn zou je
  in plaats daarvan gewoon twee volwaardige mono delay-lijnen aanroepen met
  de volle `fs`, één per kanaal. Dit compromis staat expliciet in de
  Javadoc van de klasse.

### 3.3 Buffergrootte

De buffer moet groot genoeg zijn voor de maximale vertraging plus één extra
sample voor de interpolatiegrens:

```
bufferLengte = ceil(fs * maxDelay_ms / 1000) + 1
```

Voor MONO (2400 ms bij 44,1 kHz) is dat ≈ 105 841 samples (~423 KB als
float-array); voor ALT (1200 ms bij de gehalveerde sample rate) ≈ 26 461
samples per buffer.

## 4. `ChorusFlangerBlock`

Chorus en flanger zijn beide **gemoduleerde, korte delays**. Het verschil
zit in de tijdschaal, de aan-/afwezigheid van feedback en de
parameter-mapping — niet in het onderliggende principe.

### 4.1 De LFO (Low Frequency Oscillator)

Beide effecten moduleren de delaytijd met een sinusgolf:

```
lfo[n] = sin(φ[n])
φ[n+1] = φ[n] + 2π * f_rate / fs      (mod 2π)
```

`f_rate` is de modulatiefrequentie in Hz, afgeleid van de `rate`-parameter
(0–100) via een lineaire mapping naar een bruikbaar Hz-bereik:

```
f_rate = f_min + (rate/100) * (f_max - f_min)
```

met `f_min = 0,05 Hz` en `f_max = 5 Hz` (chorus) resp. `10 Hz` (flanger).
*(De exacte Hz-grenzen staan niet in de MV-8800-manual; dit is een
ontwerpkeuze, zie §5.)*

### 4.2 Gemoduleerde delaytijd

De ogenblikkelijke delaytijd is een basiswaarde plus een sinusvormige
afwijking:

```
D_ms[n] = D_base + D_depth * lfo[n]
```

`D_depth` wordt afgeleid uit de `depth`-parameter (0–100). Dit is exact
hetzelfde mechanisme als frequentiemodulatie, maar dan toegepast op een
delaytijd in plaats van een toonhoogte — vandaar dat het gepaard gaat met
een hoorbare *pitch wobble*: een kortere delay betekent een kleinere
groepsvertraging, wat door het oor als een lichte toonhoogteverschuiving
wordt waargenomen (vergelijkbaar met het Doppler-effect).

### 4.3 Chorus-modus

```
D_base  = 20 ms                         (vast)
D_depth = (depth/100) * 5 ms            (± 5 ms rond 20 ms bij depth = 100)
feedback = 0
out[n]  = 0,5 * x[n] + 0,5 * y_delay[n]
```

Geen feedback: chorus is een puur *feedforward* effect. Meerdere,
onderling net iets verschillende vertragingen die met de brondelay
optellen simuleren het effect van meerdere, licht ontstemde stemmen die
tegelijk spelen — vandaar "chorus" (koor). `manual` en `resonance` hebben
hier bewust geen effect, conform de manual.

### 4.4 Flanger-modus

```
D_base   = manual_min + (manual/100) * (manual_max - manual_min)   [0,5–10 ms]
D_depth  = (depth/100) * k * D_base                                 (k = 0,9)
feedback = (resonance/100) * g_max                                  (g_max = 0,95)

buffer[write] = x[n] + feedback * y_delay[n]
out[n]        = 0,5 * x[n] + 0,5 * y_delay[n]
```

Het verschil met chorus zit in twee dingen:

1. **Veel kortere basisdelay** (submilliseconden tot ~10 ms i.p.v. 20 ms).
   Bij zulke korte vertragingen ontstaat er interferentie tussen het
   directe en vertraagde signaal: sommige frequenties versterken elkaar,
   andere doven elkaar uit. Dit heet een **kamfilter (comb filter)**. Voor
   een delay van `D` samples liggen de uitdovingen (notches) bij:

   ```
   f_notch(k) = (2k + 1) * fs / (2 * D_samples),   k = 0, 1, 2, …
   ```

   Omdat `D` continu wordt gemoduleerd door de LFO, "vegen" deze notches
   op en neer door het spectrum — dat is precies het karakteristieke
   metalige, "wooshende" geluid van een flanger.

2. **Feedback via `resonance`.** Door de vertraagde sample terug in de
   buffer te mengen ontstaat een *recursief* kamfilter (een IIR-structuur
   in plaats van FIR), waarbij de pieken/dalen in het spectrum veel
   scherper en resonanter worden naarmate `feedback` dichter bij 1 komt —
   vandaar de naam "resonance". De coëfficiënt wordt begrensd tot 0,95 in
   plaats van 1,0 om oneindige zelfversterking (instabiliteit) te
   voorkomen.

`manual` bepaalt dus de **middenfrequentie** van het kamfilter (kortere
delay → hogere notch-frequenties), precies zoals de manual beschrijft:
*"this sets the center frequency for the effect"*.

### 4.5 Modulation L-R Phase

De hardware-manual beschrijft dat de LFO van chorus/flanger de
linker- en rechterkanalen met dezelfde (NonInv) of tegengestelde (Inv,
180° verschoven) fase kan moduleren, wat de stereobreedte van het effect
bepaalt. Dit is wiskundig simpelweg een faseverschuiving van de tweede
LFO:

```
lfo_L[n] = sin(φ[n])
lfo_R[n] = sin(φ[n] + Δ),    Δ = 0 (NORM) of π (INV)
```

Omdat `process(float)` een mono-interface is, kan dit effect niet
zichtbaar worden binnen die ene methode. Daarom is er een extra methode
`processStereo(float inputL, float inputR)` toegevoegd die twee eigen
delay-buffers (`bufferL`, `bufferR`) gebruikt en de faseverschuiving
daadwerkelijk toepast. `process()` blijft de door de interface
verplichte, mono referentie-implementatie (fase 0).

## 5. Ontwerpkeuzes & aannames

De MV-8800-manual specificeert *wat* elke parameter doet, maar niet de
interne DSP-formules of exacte schaalfactoren (die zijn fabrieksgeheim).
Onderstaande keuzes zijn daarom expliciete, beargumenteerde aannames en
geen letterlijke Roland-specificaties:

| Aanname | Gekozen waarde | Motivatie |
|---|---|---|
| Sample rate | 44 100 Hz | CD-kwaliteit, gangbare standaard |
| Chorus basisdelay | 20 ms | Typische waarde voor een hoorbaar, niet-metalig chorus-effect |
| Flanger delaybereik | 0,5–10 ms | Klassiek flanger-bereik waarbinnen kamfilter-notches in het hoorbare spectrum vallen |
| Resonance-max | 0,95 | Marge onder 1,0 om filterinstabiliteit te vermijden |
| Rate-mapping | 0,05–5/10 Hz | Muzikaal bruikbaar bereik voor respectievelijk chorus en flanger |

## 6. Bekende beperkingen

- **Tempo Sync** (`tempoSync`) is als vlag aanwezig, maar er is geen BPM-
  of notewaarde-invoer beschikbaar in de huidige klassenstructuur (die zou
  extern, bijvoorbeeld vanuit een sequencer-klok, moeten worden
  aangeleverd). De rate/delaytijd wordt momenteel altijd berekend uit de
  handmatige parameter, ook als `tempoSync = true`.
- **ALT-modus** is een benadering binnen de mono-interface (zie §3.2); een
  volwaardige stereo-implementatie zou twee onafhankelijke delay-lijnen op
  volle sample rate gebruiken.
- Er wordt geen dithering of anti-aliasing toegepast op de gemoduleerde
  delay in de chorus/flanger — bij extreme `rate`/`depth`-instellingen kan
  in theorie lichte aliasing van de modulatie ontstaan; dit is voor dit
  niveau van implementatie verwaarloosbaar.

## 7. Testadvies

Voor unit tests is het handig om te toetsen op bekend gedrag i.p.v.
exacte golfvormen:

- **Delay, feedback = 0**: een enkele impuls (`1.0` gevolgd door nullen)
  moet na `D_samples` precies één keer terugkomen, geschaald met
  `fxLevel/100`.
- **Delay, ALT-modus**: stuur een impuls in en controleer dat de
  "echo" verschijnt met de vertraging die hoort bij `fs/2` in plaats van
  `fs`.
- **Chorus**: met `depth = 0` moet de uitvoer een constante (niet-
  gemoduleerde) 20 ms delay gemengd met het droge signaal zijn — geen
  hoorbare modulatie.
- **Flanger, resonance = 0**: gedraagt zich als een puur feedforward
  kamfilter; met oplopende `resonance` worden de notches scherper (te
  meten via de amplitude van het gefilterde signaal bij een notch-
  frequentie).