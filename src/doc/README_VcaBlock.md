# VcaBlock — technische toelichting

Dit document legt uit **hoe** `VcaBlock` de gain per sample berekent, en
**waarom** voor deze aanpak is gekozen. Het is geschreven op het niveau
van een HBO-opleiding Software Engineering / Embedded Systems: je wordt
verondersteld bekend te zijn met digitale signaalverwerking op
basisniveau (sample rate, discrete tijdstappen), maar niet met de
specifieke DSP-vaktaal van synthesizerbouw.

## 1. Context: wat doet een VCA?

Een VCA (*Voltage Controlled Amplifier*) is in analoge synthesizers een
versterker waarvan de versterkingsfactor (*gain*) extern wordt
aangestuurd door een spanning. In een digitale, virtuele nabootsing
vervalt de spanning: de gain is gewoon een getal tussen 0 en (theoretisch)
oneindig, waarmee elke inkomende sample wordt vermenigvuldigd:

```
output[n] = input[n] * gain[n]
```

`VcaBlock` implementeert `SignalProcessor`, dus per aangeroepen sample
(`process(float input)`) wordt precies dat gedaan: eerst de actuele
`gain` bepalen, dan vermenigvuldigen. Het interessante zit dus volledig
in **hoe `gain[n]` wordt opgebouwd**.

## 2. Discrete tijd: van "seconden" naar "samples"

Alle tijdsgebonden berekeningen (attack, decay, release, LFO) moeten per
sample een stapje vooruitgaan. Bij een sample rate `fs` (samples per
seconde) geldt: één sample komt overeen met `1 / fs` seconden. Wil je in
`T` seconden van waarde `0` naar waarde `1` bewegen met een vaste
stapgrootte, dan is die stap:

```
step = 1 / (T * fs)
```

Dit principe (lineaire interpolatie in discrete tijd) is de basis van
zowel de ADSR-envelope als de LFO in dit blok.

## 3. De ADSR-envelope

### 3.1 Van parameter naar tijd: exponentiële mapping

De handleiding specificeert `Attack`, `Decay` en `Release` als een
waarde `0..100`, maar niet naar welke tijd in seconden dat concreet
vertaalt. Dat is een bewuste ontwerpkeuze van Roland geweest waarvan de
exacte curve niet in het document staat; `VcaBlock` moet dus zelf een
aanname doen. Er is gekozen voor een **exponentiële** (in plaats van
lineaire) mapping tussen een minimum- en maximumtijd:

```
T(x) = T_min * (T_max / T_min) ^ (x / 100)
```

met `T_min = 1 ms` en `T_max = 20 s` (zie `MIN_TIME_S` / `MAX_TIME_S`).

**Waarom exponentieel en niet lineair?** Mensen ervaren tijdsduur
logaritmisch: het verschil tussen 10 ms en 20 ms attack is hoorbaar
groot, terwijl het verschil tussen 5 s en 5,01 s onhoorbaar is. Een
lineaire mapping zou de bruikbare regelruimte in het korte,
muzikaal belangrijke gebied (< 100 ms) samenpersen in een paar
percentagepunten van de knop. Vrijwel alle hardware-synthesizers
(inclusief Roland's eigen envelope-generators) gebruiken daarom een
exponentiële of vergelijkbare curve. Dit is dus een verantwoorde,
industrie-conforme aanname — geen letterlijke reconstructie van
Roland's interne firmware.

### 3.2 De toestandsmachine

De envelope is een eindige-toestandsmachine met vijf toestanden, direct
overeenkomend met het diagram op p. A-58 van de handleiding:

```
IDLE → (Trigger On) → ATTACK → DECAY → SUSTAIN → (Trigger Off) → RELEASE → IDLE
```

Per sample wordt, afhankelijk van de huidige toestand, `envLevel`
(een waarde tussen 0 en 1) bijgewerkt:

| Fase    | Beweging van `envLevel`        | Stapgrootte per sample                              |
|---------|---------------------------------|------------------------------------------------------|
| Attack  | 0 → 1                           | `1 / (T_attack * fs)`                                |
| Decay   | 1 → `sustain/100`               | `(1 - sustain/100) / (T_decay * fs)`                 |
| Sustain | constant op `sustain/100`       | n.v.t. (geen tijdscomponent, per definitie een niveau)|
| Release | laatste niveau → 0              | `releaseStartLevel / (T_release * fs)`                |

Twee ontwerpdetails zijn hier van belang:

1. **Sustain is geen tijd maar een niveau.** De handleiding noemt het
   expliciet "Sustain *Level*": het is het volume dat aangehouden wordt
   zolang de noot wordt vastgehouden (Trigger In blijft "On"), niet een
   fase met een vaste duur.
2. **Release start altijd vanaf het actuele niveau, niet vanaf 1.** Als
   een noot wordt losgelaten tijdens de Attack- of Decay-fase (voordat
   Sustain is bereikt), moet de Release-fase vanaf dát tussenliggende
   niveau naar 0 bewegen — anders ontstaat een hoorbare "sprong" in
   volume. Vandaar dat `releaseStartLevel` wordt vastgelegd op het
   moment van `triggerOff()`.

## 4. Opbouw van de gain

De uiteindelijke `gain[n]` in `computeGain()` is een combinatie van vijf
termen, in dezelfde volgorde als de parameters in de handleiding:

### 4.1 Initial Gain — basisniveau

```
base = initialGain / 100        // 0..100 → 0..1
```

Rechtstreeks uit de handleiding: *"Sets the reference volume. [...]
volume changes based on the envelope, LFO, or other input are added to
this volume level."* Dit is dus letterlijk een additieve basiswaarde,
geen multiplicatieve — vandaar `gain = base + envelopeContribution`
in plaats van een product.

### 4.2 Envelope — met Depth als schaalfactor

```
envelopeContribution = envLevel * (envDepth / 100)
```

`envDepth` loopt van 0 tot 200 (dus 0% tot 200%). Bij `envDepth = 100`
telt de envelope voor zijn volle, "natuurlijke" waarde mee; bij `200`
wordt het effect verdubbeld. Dit is een lineaire schaalfactor toegepast
op een lineair envelopeniveau — een directe vertaling van *"Sets the
depth of the envelope"*.

### 4.3 Velo Sens — invloed van de aanslagsnelheid

```
velocityNorm   = velocity / 127            // MIDI-velocity 0..127 → 0..1
velocityFactor = 1 + (velocityNorm - 1) * (velocitySens / 100)
gain *= velocityFactor
```

Dit is de enige term die iets meer uitleg verdient. Het doel: bij
`velocitySens = 0` mag de aanslagsnelheid **geen** invloed hebben
(factor moet altijd 1 zijn); bij `velocitySens = 100` moet de gain
**volledig proportioneel** worden aan de velocity. De formule is zo
gekozen dat beide randgevallen kloppen:

- `velocitySens = 0` → `velocityFactor = 1 + (velocityNorm - 1) * 0 = 1`
- `velocitySens = 100` → `velocityFactor = 1 + (velocityNorm - 1) * 1 = velocityNorm`

Voor tussenliggende waarden interpoleert de formule lineair tussen deze
twee uitersten. Dit is dezelfde wiskundige truc (lineaire interpolatie
tussen "geen effect" en "vol effect") die ook in Delay's Feedback Level
en vergelijkbare parameters in de handleiding terugkomt.

### 4.4 Ext Lev Follow — meebewegen met een extern signaal

```
extContribution = externalLevel * (extLevFollow / 100)
gain += extContribution
```

Ook hier weer additief, net als Initial Gain: het externe niveau
(bijvoorbeeld het geanalyseerde volume van een drumloop, zoals de
handleiding als voorbeeld noemt) telt naar rato op bij de gain. Merk op
dat `externalLevel` niet uit het `process(input)`-signaal zelf wordt
afgeleid, maar via `setExternalLevel()` van buitenaf wordt aangeleverd
— in de praktijk zou een aanroepende klasse hiervoor een
envelope-follower op het externe audiosignaal draaien en periodiek het
resultaat doorgeven.

### 4.5 Lfo Depth — tremolo

```
lfoFactor = 1 + lfo * (lfoDepth / 100)     // lfo ∈ [-1, 1]
gain *= lfoFactor
```

Tremolo is periodieke volumemodulatie: de gain zwelt aan en af volgens
een LFO-golfvorm. Omdat `lfo` tussen -1 en 1 ligt, ligt `lfoFactor`
tussen `1 - lfoDepth/100` en `1 + lfoDepth/100` — dus symmetrisch rond
de reeds berekende gain, precies wat je van tremolo verwacht.

### 4.6 Samengevat

```
gain = (initialGain/100 + envLevel * envDepth/100)
       * velocityFactor
       + externalLevel * extLevFollow/100
       ─── (bovenstaande som) ───
       * (1 + lfo * lfoDepth/100)
```

en tenslotte wordt de gain nooit negatief toegestaan
(`Math.max(0f, gain)`), omdat negatieve versterking hier geen zinvolle
fysische betekenis heeft (de handleiding kent dat, in tegenstelling tot
bijvoorbeeld de filter-envelope met inverteerbare depth, ook niet toe
aan de VCA-envelope).

## 5. De interne LFO

De vier golfvormen (`TRI`, `SQR`, `SAW`, `SH`) uit `SynthEnums` worden
gegenereerd met een lopende fase `lfoPhase ∈ [0, 1)`, die per sample
wordt opgehoogd met `lfoRateHz / fs`:

- **TRI** (driehoek): lineair op van -1 naar 1 in de eerste helft van de
  cyclus, lineair terug in de tweede helft.
- **SQR** (blok): -1 of 1, afhankelijk van welke helft van de cyclus.
- **SAW** (zaagtand): lineair van -1 naar 1 over de volle cyclus.
- **SH** (sample & hold): bij elke cyclus-overgang wordt één keer een
  nieuwe willekeurige waarde "bemonsterd" en vastgehouden tot de
  volgende cyclus — een digitale nabootsing van het klassieke
  sample-and-hold-circuit.

## 6. Bewuste vereenvoudigingen (en waarom dat verantwoord is)

Voor een volledig eerlijk beeld: dit is een *didactische, zelfstandig
werkende* implementatie, geen reverse-engineering van de Roland
firmware. Twee punten zijn expliciet vereenvoudigd:

1. **De LFO is lokaal aan `VcaBlock`**, terwijl deze in het echte
   apparaat een gedeeld blok is (zie het commentaar in
   `SignalProcessor.java`: alleen VCO en LFO zijn *generators*). Dat is
   hier bewust losgekoppeld, zodat `VcaBlock` op zichzelf te testen en
   te gebruiken is zonder van een aparte LFO-klasse af te hangen.
2. **De exacte A/D/R-tijdscurve** staat niet in de handleiding en is
   daarom benaderd met een exponentiële mapping (§3.1) — een
   industriestandaard-aanname, geen letterlijk overgenomen Roland-detail.

Beide keuzes zijn zo geïsoleerd (in `mapTime()` resp. `nextLfoValue()`)
dat ze later eenvoudig te vervangen zijn door een preciezere curve of
een echt gedeeld LFO-blok, zonder de rest van de klasse te hoeven
aanpassen.