# VcfBlock — technische toelichting

Vervolg op `README.md` (VcaBlock). Dit document legt uit **hoe**
`VcfBlock` de filtering per sample berekent, en **waarom** voor deze
aanpak is gekozen. Waar de opbouw hetzelfde is als bij `VcaBlock`
(envelope-toestandsmachine, exponentiële tijd-mapping, interne LFO)
wordt kort verwezen; de nadruk hier ligt op wat nieuw is: de mixer, de
cutoff-berekening en het filter zelf.

## 1. Een ontwerpprobleem: één `process(float input)`, vijf ingangen

De handleiding beschrijft de VCF als een blok met een **mixer** die vijf
bronnen samenvoegt (OSC1, OSC2, Noise, ExtIn, Ring M) vóórdat het filter
wordt toegepast. Maar de interface `SignalProcessor` legt vast:

```java
float process(float input);
```

— dus precies één inkomende sample, geen vijf. Dat is geen fout in de
opgave; het is de prijs van een generieke interface die voor alle
blokken (VCA, VCF, Delay, Chorus/Flanger) hetzelfde contract gebruikt.

**Gekozen oplossing:** de parameter `input` van `process()` wordt
geïnterpreteerd als het **ExtIn-kanaal** van de mixer — dat is namelijk
de enige mixerbron die per definitie van buiten dit blok komt. De
overige vier bronnen (OSC1, OSC2, Noise, Ring M) zijn *interne*
signaalgeneratoren binnen dezelfde synthesizer-architectuur en worden
daarom vóór het aanroepen van `process()` klaargezet via aparte setters:

```java
vcf.setOsc1Sample(osc1.process());
vcf.setOsc2Sample(osc2.process());
vcf.setNoiseSample(noise.process());
vcf.setRingModSample(ringMod.process());
float out = vcf.process(externalInputSample); // = ExtIn
```

Dit is consistent met het onderscheid dat de handleiding zelf al maakt
in `SignalProcessor.java`: VCO en LFO zijn *generators* (geen
audio-input nodig), VCF/VCA/Delay/Chorus zijn *processors* (transformeren
een binnenkomende sample). ExtIn is de enige mixerbron die letterlijk
"extern" is — vandaar de koppeling aan de interfaceparameter.

De daadwerkelijke menging gebeurt in `mixInputs()`:

```
mixed = osc1 * osc1Level/100 + osc2 * osc2Level/100
      + noise * noiseLevel/100 + extIn * extInLevel/100
      + ringMod * ringModLevel/100
```

— een rechttoe-rechtaan gewogen som, exact zoals de handleiding het
omschrijft ("Sets the input level to the VCF from each of the sound
generators. Mute unneeded sounds by setting them to 0.").

## 2. Het filter: een state-variable filter (Chamberlin-topologie)

### 2.1 Waarom dit filtertype?

De handleiding vraagt om vier filtertypes (LPF, BPF, HPF, BEF/Notch) die
**tegelijk** met dezelfde cutoff en resonantie werken, en om een
omschakelbare steilheid (-12 dB of -24 dB per octaaf). Een
*state-variable filter* (SVF) is hiervoor de standaardkeuze in digitale
audio, omdat één en dezelfde berekening **alle vier de types
gelijktijdig** oplevert — je kiest achteraf welke uitgang je gebruikt.
Dat past precies bij de eis dat `Type` een losse parameter is die je
kunt wijzigen zonder de rest van de architectuur aan te passen.

### 2.2 De formules

Per sample, per filtertrap:

```
f      = 2 * sin(pi * cutoffHz / fs)     // genormaliseerde cutoff-coëfficiënt
qInv   = 1 / Q                            // resonantie-term

low    = low + f * band
high   = input - low - qInv * band
band   = band + f * high
notch  = high + low
```

waarbij `low`, `band` de "geheugenwaarden" van het filter zijn (ze
blijven bestaan tussen twee aanroepen van `process()` in — dit is de
essentie van een *digitaal filter met geheugen*, vergelijkbaar met hoe
`envLevel` in de ADSR blijft bestaan tussen samples). Afhankelijk van
`filterType` wordt `low` (LPF), `band` (BPF), `high` (HPF) of `notch`
(BEF) teruggegeven.

**Waarom `f = 2·sin(π·fc/fs)`?** Dit is de bekende Chamberlin-
benadering van de *bilineaire transformatie* die een continue
(analoge) filtervergelijking omzet naar een discrete (per-sample)
vergelijking. De sinus-vorm compenseert voor het feit dat een digitaal
systeem periodiek is: bij lage cutofffrequenties (ten opzichte van de
sample rate) gedraagt de formule zich vrijwel lineair, dichter bij de
Nyquist-frequentie (`fs/2`) buigt hij af om instabiliteit te voorkomen.
De implementatie houdt de cutoff daarom altijd ruim onder Nyquist
(`MAX_CUTOFF_HZ() = min(20 kHz, 0.45 · fs)`).

### 2.3 Van -12 dB naar -24 dB: twee trappen in serie

Eén SVF-trap is wiskundig een *tweede-orde* filter: dat levert van
nature een steilheid van **-12 dB per octaaf** op buiten de
cutofffrequentie. Om de -24 dB/octaaf optie te krijgen, wordt exact
dezelfde trap **twee keer na elkaar** toegepast (de uitgang van trap 1
is de ingang van trap 2, met identieke cutoff en resonantie):

```
stage1Out = runStage(input,      f, qInv, stage1-geheugen)
output    = runStage(stage1Out,  f, qInv, stage2-geheugen)   // alleen bij -24 dB
```

Twee tweede-orde filters in serie vormen samen een *vierde-orde*
filter: 2 × (-12 dB/octaaf) = **-24 dB/octaaf**. Dit is precies wat de
handleiding bedoelt met *"Some analog synthesizers featured -12
dB/octave, -24 dB/octave, or other slopes"* — analoge synthesizers
(bijv. de Roland Jupiter/Juno-serie) bereikten -24 dB/octaaf vaak
letterlijk door twee filtertrappen te cascaderen, dus deze digitale
implementatie volgt een historisch verantwoorde aanpak.

## 3. Opbouw van de cutofffrequentie

De cutoff wordt, net als bij `VcaBlock`, opgebouwd uit een basiswaarde
plus een aantal contributies — maar hier allemaal in een
**genormaliseerde 0..1-schaal** die pas aan het eind naar Hertz wordt
omgezet. Dat is nodig omdat cutofffrequenties zich logaritmisch
gedragen (zie §3.1 hieronder), en optellen/vermenigvuldigen van Hertz-
waarden direct geen muzikaal zinvol resultaat geeft.

```
cutoffNorm =
      cutoffFreq/100                              // 1) basiswaarde
    + envLevel * (envDepth/100)                    // 2) filter-envelope
    + velocityNorm * (velocitySens/100)             // 3) velocity
    + (octavesFromReference / totalOctaves)         // 4) key follow (optioneel)
    + externalLevel * (extLevFollow/100)            // 5) ext lev follow
    + lfo * (lfoDepth/100)                          // 6) LFO (vibrato)

cutoffNorm = clamp(cutoffNorm, 0, 1)

cutoffHz = MIN_CUTOFF_HZ * (MAX_CUTOFF_HZ / MIN_CUTOFF_HZ) ^ cutoffNorm
```

### 3.1 Waarom exponentieel mappen naar Hertz?

Toonhoogte en klankkleur worden door het gehoor logaritmisch
waargenomen: het verschil tussen 100 Hz en 200 Hz (één octaaf) klinkt
even groot als tussen 1000 Hz en 2000 Hz (ook één octaaf), terwijl het
absolute verschil in Hertz tien keer zo groot is. Vandaar dezelfde
exponentiële-curve-aanpak als bij de ADSR-tijden in `VcaBlock`:

```
cutoffHz(x) = MIN_HZ * (MAX_HZ / MIN_HZ) ^ x,   x ∈ [0, 1]
```

met `MIN_HZ = 20 Hz` (ondergrens hoorbaar bereik) en
`MAX_HZ = min(20 kHz, 0,45·fs)` (bovengrens: hoorbaar bereik, maar nooit
te dicht bij Nyquist).

### 3.2 Envelope Depth is hier bipolair (-100..100)

Anders dan bij de VCA (`Depth: 0..200`) is de Filter Envelope Depth
`-100..100`. De handleiding zegt expliciet: *"If a negative value is
selected for the envelope depth, the envelope shape is inverted."* Dat
gedrag ontstaat automatisch uit de formule `envLevel * (envDepth/100)`:
`envLevel` is altijd ≥ 0 (het loopt van 0 naar 1 en terug), dus een
negatieve `envDepth` keert simpelweg het teken van de bijdrage om — de
envelope trekt de cutoff dan omláág in plaats van omhóóg tijdens de
attack-fase. Er was geen aparte "invert"-vlag nodig; de inversie zit al
in de wiskunde besloten.

### 3.3 Cutoff Key Follow

Wanneer `cutoffKeyFollow = true`, verschuift de cutoff mee met de
gespeelde noot, zodat hogere noten relatief even helder blijven
klinken (net als bij een akoestisch instrument, waar boventonen van
hogere noten van nature hoger liggen):

```
octavesFromReference = (noteNumber - 60) / 12       // 60 = MIDI C4
totalOctaves          = log2(MAX_HZ / MIN_HZ)
contribution          = octavesFromReference / totalOctaves
```

Referentienoot is C4 (MIDI-nummer 60): op die noot heeft key follow per
definitie geen effect (`contribution = 0`); elke octaaf hoger of lager
verschuift de cutoff met een evenredig deel van het totale
(logaritmische) cutoffbereik.

### 3.4 Velo Sens en Ext Lev Follow

Beide volgen hetzelfde patroon als in `VcaBlock`: een lineaire
schaalfactor tussen 0 (geen effect) en 100 (vol effect), hier direct
opgeteld bij de genormaliseerde cutoff in plaats van bij de gain. Merk
op dat `extLevFollow` bij de VCF, net als `envDepth`, bipolair is
(-100..100) — de handleiding staat hier dus toe dat een extern signaal
de cutoff zowel kan *verhogen* als *verlagen*, in tegenstelling tot de
VCA waar Ext Lev Follow enkel 0..100 is (het volume kan daar alleen
worden bijgeteld, niet worden "weggetrokken").

## 4. Resonantie

```
Q(x) = MIN_Q * (MAX_Q / MIN_Q) ^ x,   x = resonance/100
```

met `MIN_Q ≈ 0,55` (nagenoeg geen resonantiepiek) en `MAX_Q = 20`
(uitgesproken, maar net binnen de stabiliteitsgrenzen van dit
filteralgoritme). Ook hier weer een exponentiële in plaats van lineaire
mapping, om dezelfde reden als bij cutoff en ADSR-tijden: de
waarneming van "scherpte" van een resonantiepiek is niet lineair met Q.

De handleiding waarschuwt expliciet: *"If the resonance value is raised
too much, extreme oscillation can arise."* Dat is inherent aan elk
resonant filter met feedback (de term `qInv * band` in de
filterformule) en geen implementatiefout — vandaar dat `MAX_Q` bewust
begrensd is op een waarde die hoorbaar resonant is maar niet
oncontroleerbaar zelf-oscilleert.

## 5. Wat is hergebruikt uit `VcaBlock`

Om onnodige duplicatie in deze toelichting te voorkomen: de
ADSR-toestandsmachine (§3 in `README.md`), de exponentiële
tijd-mapping, en de interne LFO met vier golfvormen zijn in `VcfBlock`
één-op-één dezelfde aanpak als in `VcaBlock` — alleen wordt het
resultaat hier gebruikt om de cutofffrequentie te sturen in plaats van
de gain. Zie `README.md` voor de volledige onderbouwing daarvan.

## 6. Bewuste vereenvoudigingen

1. **De ExtIn-koppeling aan `process(input)`** (§1) is een ontwerpkeuze
   die nodig is door de vaste interface-signatuur, geen letterlijke
   Roland-implementatiedetail.
2. **De Chamberlin-SVF** is een veelgebruikte, numeriek eenvoudige
   filtertopologie die het gevraagde gedrag (vier types, twee
   steilheden, resonantie) correct benadert, maar is niet per se
   identiek aan het exacte filterontwerp in de MV-8800-firmware (dat is
   niet publiek gespecificeerd). Voor educatieve/architecturale
   doeleinden is dit een verantwoorde en veelgebruikte keuze.
3. **Key follow, velocity en ext-lev-follow worden additief in de
   genormaliseerde cutoffschaal gecombineerd.** De handleiding
   specificeert niet of deze bronnen additief dan wel multiplicatief
   zouden moeten samenwerken; er is voor additief gekozen omdat dit,
   net als bij `VcaBlock`, de eenvoudigste en meest voorspelbare aanpak
   is en goed aansluit bij hoe de VCA-sectie zijn eigen bronnen
   combineert.