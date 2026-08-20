# VcoBlock — technische toelichting 

`VcoBlock.java` bevat de meeste wiskunde van de drie blokken: toonhoogteberekening op basis van de 12-toons gelijkzwevende stemming, exponentiële vibrato-modulatie, pulsbreedtemodulatie en ring-modulatie (product-naar-som-identiteiten). Dit document leidt elk onderdeel af vanuit eerste principes.

## 1. Van notenummer naar frequentie: de 12-toons gelijkzwevende stemming

### Waarom niet lineair?
Een veelgemaakte denkfout is dat toonhoogte lineair zou moeten schalen met het notenummer (bijv. "+1 Hz per notenummer"). Dat is akoestisch onjuist: het menselijk oor ervaart toonhoogte **logaritmisch** — een octaaf omhoog (bijv. van A4 naar A5) betekent altijd een **verdubbeling** van de frequentie, ongeacht het startpunt. Dit is een empirisch gegeven uit de psychoakoestiek, en de wiskundige stemming die daarop is gebaseerd, heet de **12-toons gelijkzwevende stemming** (12-TET).

### Afleiding van de formule
We willen een functie `f(n)` zodat:
1. Elke stap van 12 halve tonen de frequentie verdubbelt: `f(n + 12) = 2 · f(n)`
2. Elke halve toon is een **gelijke verhouding** (vandaar "gelijkzwevend"): `f(n+1)/f(n) = r` (constant voor elke n)

Uit voorwaarde 1 en 2 volgt: als 12 stappen van verhouding `r` samen een factor 2 geven, dan `r¹² = 2`, dus:

```
r = 2^(1/12)   ≈ 1,05946
```

Met een referentiepunt `(n₀, f₀) = (69, 440 Hz)` — notenummer 69 is per MIDI-conventie de kamertoon A4 — volgt de algemene formule:

```
f(n) = f₀ · r^(n − n₀) = 440 · 2^((n − 69)/12)
```

Dit is exact de code:
```java
double semitoneOffset = (effectiveNote - A4_NOTE_NUMBER) + coarse + (fine / 100.0);
return A4_FREQUENCY * Math.pow(2.0, semitoneOffset / 12.0);
```

**Verificatie:** `f(69) = 440 · 2⁰ = 440 Hz` ✓. `f(81) = 440 · 2^(12/12) = 440 · 2 = 880 Hz` (een octaaf hoger) ✓.

### Coarse en Fine als extra termen in de exponent
Coarse-tuning (in halve tonen) en Fine-tuning (in cent, waarbij 1 cent = 1/100 halve toon) zijn beide **verschuivingen van het notenummer vóór de exponent**, niet aparte vermenigvuldigingen ná de frequentieberekening. Dat is wiskundig noodzakelijk: omdat de schaal exponentieel is, moet je verschuivingen *optellen in de exponent* om ze consistent te laten zijn met de rest van de stemming:

```
exponent = (n − 69 + coarse + fine/100) / 12
```

Als je in plaats daarvan `f_finaal = f(n) + coarse_Hz` zou doen (een lineaire optelling ná de frequentieberekening), zou een coarse-verschuiving van bijvoorbeeld 12 een ander effect hebben bij lage dan bij hoge notenummers — dat is akoestisch fout, want 12 halve tonen moet altijd exact een octaaf (factor 2) zijn, ongeacht de startfrequentie. De exponentiële opbouw garandeert deze schaalinvariantie.

**Stemreferentie A4 = 442 Hz.** De handleiding vermeldt dat je hiervoor de Fine-referentie niet op 0 maar op +8 zet. Controle: `fine = 8 → exponent-bijdrage = 8/100/12`, dus `f(69) = 440 · 2^(8/1200) ≈ 440 · 1,00463 ≈ 442,0 Hz` ✓ — de code hoeft hiervoor niet apart aangepast te worden, het volgt automatisch uit de formule.

## 2. Vibrato: exponentiële in plaats van additieve modulatie

```java
osc1Freq *= Math.pow(2.0, (lfoValue * (osc1VibratoDepth / 100.0)) / 12.0);
```

Dit is dezelfde exponentiële logica als hierboven, maar nu toegepast als een **multiplicatieve modulatiefactor** op een reeds berekende frequentie:

```
f'(t) = f · 2^(d · L(t) / 12)
```

waarbij `L(t) ∈ [−1, 1]` de LFO-waarde is en `d = depth/100 ∈ [0,1]` de modulatiediepte. De maximale uitwijking is dus `±d` halve tonen rond de basisfrequentie. Zou je in plaats daarvan additief moduleren (`f' = f + d·L(t)·constante`), dan zou dezelfde absolute Hz-afwijking bij een lage bastoon een veel grotere *waargenomen* toonhoogteverandering geven dan bij een hoge toon — vibrato zou dan "ongelijk" klinken over het klavier. De multiplicatieve/exponentiële aanpak is dus geen implementatiedetail maar een akoestische noodzaak, direct volgend uit dezelfde logaritmische-perceptie-redenering als in sectie 1.

## 3. Cross Modulation: een vereenvoudigde vorm van FM-synthese

```java
double xModAmount = (osc1CrossMod / 100.0) * osc2PreviewValue;
osc1Freq *= Math.pow(2.0, xModAmount);
```

Dit is structureel identiek aan de vibrato-formule, maar met een essentieel verschil: in plaats van een *langzame* LFO-waarde wordt hier de *audiofrequente* waarde van OSC2 gebruikt als modulator. Dit is de kernidee van **frequentiemodulatie-synthese (FM)**, zoals gepopulariseerd door de Yamaha DX7:

```
f_OSC1(t) = f_OSC1,basis · 2^(m · x_OSC2(t))
```

waarbij `m = crossMod/100` de modulatie-index is. Omdat `x_OSC2(t)` zelf een periodiek signaal is met dezelfde orde van grootte als de audiofrequentie, ontstaan er door deze modulatie **zijbanden**: nieuwe frequentiecomponenten op `f_OSC1 ± k·f_OSC2` (voor gehele k), met amplitudes die door Besselfuncties worden bepaald in de volledige FM-theorie. Dat is precies wat de handleiding bedoelt met "the increased overtones make the sound more powerful" — het is geen subjectieve uitspraak maar een direct gevolg van deze zijbandvorming.

## 4. Pulsbreedtemodulatie (PWM): een tijdsafhankelijke drempelwaarde

Een pulsgolf met dutycycle `D ∈ (0,1)` wordt gedefinieerd als:

```
y(φ) = { 1   als φ < D
       { −1  als φ ≥ D
```

Bij `D = 0.5` is dit gelijk aan de blokgolf uit de LFO (zie LFO-README, sectie 3.3) — de blokgolf is dus een speciaal geval van de pulsgolf. PWM betekent dat `D` zelf tijdsafhankelijk is, gestuurd door de LFO:

```
D(t) = D₀ + m · L(t),   geclampt op (0.01, 0.99)
```

In de code:
```java
double dutyCycle = clamp((pulseWidth / 100.0) + pwmAmount, 0.01, 0.99);
```

De clamping op `(0.01, 0.99)` in plaats van `(0, 1)` is geen wiskundige noodzaak maar een **numerieke veiligheidsmarge**: bij `D → 0` of `D → 1` nadert de pulsbreedte nul, wat een extreem hoog boventonengehalte (en potentieel inaudible of clipping-gedrag) veroorzaakt — precies de waarschuwing die de handleiding zelf geeft ("the periodic sound may become inaudible").

## 5. Ring Modulatie: product-naar-som-identiteiten

### De kernvraag
Waarom levert vermenigvuldiging van twee golven (`y = x₁ · x₂`) klanken op die niet in de oorspronkelijke golfvormen voorkomen? Het antwoord volgt direct uit een trigonometrische identiteit.

### Afleiding
Beschouw twee zuivere sinustonen met frequenties `f₁` en `f₂`:

```
x₁(t) = sin(2π f₁ t)
x₂(t) = sin(2π f₂ t)
```

De **product-naar-som-identiteit** uit de trigonometrie stelt:

```
sin(a) · sin(b) = ½ [cos(a − b) − cos(a + b)]
```

Toegepast op `a = 2π f₁ t` en `b = 2π f₂ t`:

```
x₁(t) · x₂(t) = ½ [cos(2π(f₁−f₂)t) − cos(2π(f₁+f₂)t)]
```

Het product van twee tonen met frequenties `f₁` en `f₂` bevat dus **geen** energie meer op `f₁` of `f₂` zelf, maar uitsluitend op de **somfrequentie** `f₁+f₂` en de **verschilfrequentie** `f₁−f₂`. Dit verklaart wiskundig exact waarom de handleiding stelt dat ring-modulatie "overtones not found in either waveform" oplevert, en waarom het resultaat vaak metaalachtig en onharmonisch klinkt: als `f₁` en `f₂` geen simpele geheeltallige verhouding hebben, zijn `f₁+f₂` en `f₁−f₂` dat ook niet ten opzichte van de oorspronkelijke tonen.

### Implementatie
```java
double ringModValue = ringInput1 * ringInput2;
```

De code implementeert deze vermenigvuldiging direct in het tijdsdomein — je hoeft de Fourier-analyse hierboven niet expliciet uit te rekenen om het effect te horen, maar de afleiding verklaart *waarom* een simpele vermenigvuldiging (rekenkundig triviaal) akoestisch zo'n rijk resultaat geeft.

## 6. Mixing en normalisatie

```java
double mixed = osc1Value + osc2Value + noiseValue + ringModValue;
return (float) clamp(mixed / 4.0, -1.0, 1.0);
```

Bij het optellen van `k` onafhankelijke signalen met elk een bereik `[−1,1]` kan de som in het slechtste geval `[−k, k]` bereiken. Delen door `k` (hier 4) is een **conservatieve normalisatie**: het garandeert dat het resultaat altijd binnen `[−1,1]` blijft zónder dat clipping (het afkappen van pieken) nodig is, ten koste van een lager gemiddeld uitgangsniveau wanneer niet alle bronnen tegelijk op hun maximum staan. De extra `clamp(...,-1,1)` is daardoor eigenlijk overbodig bij correcte invoerwaarden, maar dient als vangnet mocht een van de deelsignalen (bijvoorbeeld door afronding) net buiten het verwachte bereik vallen.
