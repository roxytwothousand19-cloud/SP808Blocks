# LfoBlock — technische toelichting 

Dit document beschrijft de wiskundige onderbouwing van `LfoBlock.java`. Waar de MBO-versie de formules *toepast*, wordt hier elke formule *afgeleid*: welk wiskundig principe eronder zit, en waarom die keuze correct is voor digitale audio.

## 1. Lineaire interpolatie: van rate-knop naar Hertz

### Probleemstelling
De UI-parameter `rate` is een geheel getal op het interval [0, 100]. We willen dit lineair afbeelden op het interval [0.1, 20.0] Hz. Dit is een **lineaire interpolatie** (ook wel *lerp*) tussen een boven- en ondergrens.

### Afleiding
Een lineaire interpolatie tussen twee waarden `y₀` en `y₁`, met een genormaliseerde parameter `t ∈ [0, 1]`, wordt in algemene vorm gegeven door:

```
y(t) = y₀ + t · (y₁ − y₀)
```

Dit is de vergelijking van een rechte lijn door de punten (0, y₀) en (1, y₁). Om `t` te krijgen, normaliseren we eerst de invoer:

```
t = rate / 100        (rate ∈ [0, 100]  →  t ∈ [0, 1])
```

Met `y₀ = 0.1` en `y₁ = 20.0` volgt:

```
f(rate) = 0.1 + (rate / 100) · (20.0 − 0.1)
```

Dit is exact de regel in de code:
```java
return 0.1 + (rate / 100.0) * (20.0 - 0.1);
```

**Controle op de grenzen** (belangrijk om te bewijzen dat de afleiding klopt):
- `rate = 0` → `t = 0` → `f = 0.1 + 0 = 0.1 Hz` ✓
- `rate = 100` → `t = 1` → `f = 0.1 + 1 · 19.9 = 20.0 Hz` ✓

De functie is **monotoon stijgend** (de afgeleide naar `rate` is een positieve constante, `19.9/100`), dus elke rate-waarde geeft een unieke frequentie — er is geen dubbelzinnigheid.

## 2. De faseaccumulator: discrete integratie van frequentie

### Het probleem: continue tijd vs. discrete samples
Een analoge oscillator wordt beschreven door een continue fasefunctie `φ(t) = 2π·f·t`. In digitale audio bestaat "continue tijd" niet — we hebben alleen discrete tijdstippen `t_n = n / f_s`, waarbij `f_s` de samplerate is (bijv. 44100 Hz) en `n` het samplenummer.

### Afleiding van de faseaccumulator
We normaliseren de fase naar het interval [0, 1) in plaats van [0, 2π), omdat dit rekenkundig eenvoudiger is (geen constante `2π` nodig in elke golfvorm-berekening). De fase op sample `n` is:

```
φ[n] = (f · n) / f_s   mod 1
```

In plaats van dit voor elke `n` opnieuw uit te rekenen (wat een vermenigvuldiging per sample kost), gebruiken we een **recursieve** formulering — een faseaccumulator:

```
φ[n] = φ[n−1] + Δφ    mod 1,     waarbij  Δφ = f / f_s
```

Dit is wiskundig gezien de discrete tegenhanger van integratie: continue integratie van een constante frequentie geeft een lineair oplopende fase; hier vervangen we de integraal door een **cumulatieve som** (Riemann-som met stapgrootte 1 sample). Dit is exact wat in de code gebeurt:

```java
phase += freqHz / sampleRate;
if (phase >= 1.0) phase -= 1.0;
```

De `if`-aftrekking implementeert de modulo-operatie: zodra `φ ≥ 1`, is er een volledige cyclus voltooid en "wikkelen" we terug naar het begin.

**Belangrijk voor de juistheid:** volgens het Nyquist-Shannon-theorema moet `f < f_s / 2` gelden om aliasing te voorkomen. Bij een LFO (max. 20 Hz) tegenover een samplerate van 44100 Hz is dit met grote marge het geval, dus dit is hier geen risico — in tegenstelling tot audio-oscillatoren (zie VCO-README).

## 3. De golfvormfuncties: afleiding per vorm

Elke golfvorm is een functie `w: [0,1) → [−1, 1]` van de fase.

### 3.1 Zaagtand (SAW)
De simpelste vorm: een lineaire ramp van −1 naar 1 over één cyclus, met een reset. Zonder centrering zou dat `y = 2φ − 1` zijn (van 0→1 naar −1→1). De code gebruikt echter een **gecentreerde** variant:

```
y(φ) = 2 · (φ − ⌊φ + 0.5⌋)
```

De term `⌊φ + 0.5⌋` rondt `φ` af naar het dichtstbijzijnde gehele getal. Voor `φ ∈ [0, 0.5)` is dit 0, voor `φ ∈ [0.5, 1)` is dit 1. Het effect: de golf loopt van −1 (bij φ=0) naar bijna +1 (bij φ→1), maar met de sprong gecentreerd rond `φ = 0.5` in plaats van `φ = 0`. Dit is een fasekeuze, geen wiskundige noodzaak — het bepaalt alleen waar in de cyclus de discontinuïteit zit.

### 3.2 Driehoek (TRI)
De driehoekgolf is wiskundig de **absolute waarde** van een (gecentreerde) zaagtandgolf, geschaald met factor 2:

```
y(φ) = 4 · |φ − ⌊φ + 0.5⌋| − 1
```

Afleiding: laat `s(φ) = φ − ⌊φ + 0.5⌋`, de gecentreerde zaagtand met bereik [−0.5, 0.5). Dan is `|s(φ)|` een functie met bereik [0, 0.5] die symmetrisch op- en afloopt — dit is precies de vorm van een driehoek, maar met amplitude 0,5 in plaats van 1. Om dit naar het bereik [−1, 1] te brengen: vermenigvuldig met `2/0.5 = 4` en trek 1 af om te centreren rond 0:

```
4 · |s(φ)| ∈ [0, 2]   →   4 · |s(φ)| − 1 ∈ [−1, 1]
```

### 3.3 Blokgolf (SQR)
Dit is een **stapfunctie** (Heaviside-achtig), geen continue functie:

```
y(φ) = { 1   als φ < 0.5
       { −1  als φ ≥ 0.5
```

Dit is de eenvoudigste golfvorm wiskundig gezien, maar audio-technisch het "rijkst" aan boventonen: de Fourier-reeks van een blokgolf bevat alle oneven harmonischen met amplitude `1/n` (n = 1, 3, 5, …). Dit verklaart waarom blokgolven een "voller" of "buziger" geluid hebben dan een driehoekgolf — een detail dat in de handleiding niet wordt uitgelegd maar relevant is voor het begrijpen van het klankkarakter.

### 3.4 Sample & Hold (S/H)
Dit is geen deterministische functie van `φ`, maar een **stochastisch proces**: bij elke fase-wraparound (φ gaat van bijna 1 terug naar 0) wordt een nieuwe uniform verdeelde stochastische variabele getrokken:

```
X ~ Uniform(−1, 1),   vernieuwd telkens wanneer φ[n] < φ[n−1]  (d.w.z. bij elke cyclus)
```

In de code:
```java
if (phase >= 1.0) {
    phase -= 1.0;
    shHoldValue = (random.nextDouble() * 2.0) - 1.0;
}
```
De transformatie `2·U − 1` waarbij `U ~ Uniform(0,1)` (wat `Random.nextDouble()` teruggeeft) is de standaardmanier om een uniforme verdeling op [0,1] te herschalen naar [−1,1]: vermenigvuldig met de lengte van het doelinterval (2) en verschuif met de ondergrens (−1).

## 4. De delay/swell-envelope: een piecewise-lineaire functie

De envelope is een functie van de tijd sinds de trigger, opgebouwd uit twee lineaire stukken:

```
E(t) = { t / T_swell     als  t < T_swell
       { 1                als  t ≥ T_swell
```

waarbij `T_swell` de swell-tijd in samples is: `T_swell = (fadeTime/100) · 5 · f_s`.

Dit is wiskundig een **min-functie**: `E(t) = min(1, t / T_swell)`, precies zoals de code:
```java
double t = samplesSinceTrigger / swellSamples;
return Math.min(1.0, t);
```
Het eerste stuk is een rechte lijn door de oorsprong met richtingscoëfficiënt `1/T_swell` (hoe langer de swell-tijd, hoe kleiner de helling, hoe geleidelijker de opbouw). Het tweede stuk is een constante — de functie is continu op het overgangspunt `t = T_swell` (beide stukken geven daar de waarde 1), dus er is geen sprong of klik hoorbaar.

## 5. Tempo Sync: eenhedenanalyse

```
f_sync = (BPM / 60) / syncBeats
```

Dimensieanalyse maakt dit inzichtelijk:

```
[BPM] = beats/minuut
BPM/60 = beats/minuut ÷ 60 seconden/minuut = beats/seconde  (= Hz, want 1 beat = 1 cyclus)
(beats/seconde) / (beats/cyclus) = cycli/seconde = Hz
```

De deling door `syncBeats` (uitgedrukt in "beats per LFO-cyclus") zet de eenheid "beats per seconde" om naar "cycli per seconde", oftewel Hz — dezelfde eenheid als de vrije-rate-berekening uit sectie 1. Dat is essentieel: beide takken van de code (sync en non-sync) moeten dezelfde eenheid opleveren, anders zou de faseaccumulator in sectie 2 een verkeerde snelheid krijgen.
