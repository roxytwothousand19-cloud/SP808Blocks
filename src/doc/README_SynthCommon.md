# SynthCommon — technische toelichting

`SynthCommon.java` bevat weinig continue wiskunde — het is vooral **discrete/logische** logica: intervalrekening (clamping), toestandsdetectie (flanken) en een additief offsetmodel. Dit document leidt elk van deze mechanismen formeel af.

## 1. Clamping als intervalprojectie

### Formele definitie
Clamping is wiskundig een **projectie** van een willekeurig getal `x ∈ ℝ` op een gesloten interval `[a, b]`:

```
clamp(x, a, b) = max(a, min(b, x))
```

### Bewijs dat dit correct werkt
We tonen aan dat `clamp(x, a, b) ∈ [a, b]` voor elke `x`, in drie gevallen:

1. **x < a:** `min(b, x) = x` (want `x < a ≤ b`), dan `max(a, x) = a` (want `x < a`). Resultaat: `a`. ✓ binnen bereik.
2. **x > b:** `min(b, x) = b`, dan `max(a, b) = b` (want `a ≤ b`). Resultaat: `b`. ✓ binnen bereik.
3. **a ≤ x ≤ b:** `min(b, x) = x` (want `x ≤ b`), dan `max(a, x) = x` (want `x ≥ a`). Resultaat: `x`, ongewijzigd. ✓

Deze functie is een **idempotente projectie**: `clamp(clamp(x,a,b), a,b) = clamp(x,a,b)` — een tweede toepassing verandert niets, wat aantoont dat het resultaat altijd al binnen het interval ligt.

In de code:
```java
private int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
}
```

Dit patroon wordt op elke setter toegepast, zodat de klasse een **invariant** garandeert: op elk moment na constructie geldt `velocity ∈ [0,127] ∧ noteNumber ∈ [0,127] ∧ portamentoTime ∈ [0,100] ∧ bendRange ∈ [0,12]`. `isValid()` is niets anders dan de conjunctie (logische EN) van al deze intervalcondities, zonder de projectie toe te passen — een **predikaat** in plaats van een **transformatie**.

## 2. De domeinen van de parameters: waarom deze grenzen?

| Parameter | Interval | Cardinaliteit | Herkomst |
|---|---|---|---|
| Velocity | [0, 127] | 128 waarden | 7-bit MIDI-veld: `2⁷ = 128` mogelijke waarden (0…127) |
| Note Number | [0, 127] | 128 waarden | Zelfde 7-bit MIDI-encodering |
| Portamento Time | [0, 100] | 101 waarden | Percentage-achtige UI-schaal, geen MIDI-standaard |
| Bend Range | [0, 12] | 13 waarden | 12 halve tonen = 1 octaaf in de 12-toons gelijkzwevende stemming (zie VCO-README) |
| Modulation (elk) | [−100, 100] | 201 waarden | Symmetrisch interval rond 0, omdat het een *offset* is (zie sectie 4) |

De MIDI-velden zijn 7-bit omdat het MIDI-protocol (uit 1983) elk databyte beperkt tot 7 bruikbare bits — de 8ste bit is gereserveerd om statusbytes van databytes te onderscheiden. Dit is de wiskundige/technische reden achter het getal 127 dat in bijna elke synthesizer-specificatie terugkomt.

## 3. Flankdetectie: een discreet toestandsautomaat

### Formalisering
`triggerIn` is een booleaanse tijdreeks `x[n] ∈ {0, 1}`. We willen twee gebeurtenissen detecteren:

```
Stijgende flank op n:  x[n] = 1  ∧  x[n−1] = 0
Dalende flank op n:    x[n] = 0  ∧  x[n−1] = 1
```

Dit is een eersteorde **eindige-toestandsautomaat** (finite state machine) met twee toestanden (Off, On) en twee overgangen. De code bewaart de vorige toestand impliciet in het veld `this.triggerIn`, en vergelijkt die met de nieuwe invoerwaarde vóórdat het veld wordt bijgewerkt:

```java
public void setTriggerIn(boolean triggerIn) {
    if (triggerIn && !this.triggerIn) {        // x[n]=1, x[n-1]=0
        // Note On: trigger LFO, VCF, VCA
    } else if (!triggerIn && this.triggerIn) {   // x[n]=0, x[n-1]=1
        // Note Off: release VCF, VCA
    }
    this.triggerIn = triggerIn;   // x[n-1] ← x[n] voor de volgende aanroep
}
```

De volgorde is cruciaal: de vergelijking gebeurt **vóór** de toewijzing. Zou je `this.triggerIn = triggerIn` als eerste regel zetten, dan zou `this.triggerIn` altijd gelijk zijn aan `triggerIn` op het moment van de `if`-check, en zou geen enkele flank ooit gedetecteerd worden — de conditie `triggerIn && !this.triggerIn` zou dan altijd `false` zijn wanneer `triggerIn = true`. Dit is een klassieke valkuil bij het implementeren van edge-detectors.

### Verband met logische XOR
De disjunctie van beide flankcondities is logisch equivalent aan een exclusieve OF tussen de twee toestanden:

```
(x[n]=1 ∧ x[n-1]=0) ∨ (x[n]=0 ∧ x[n-1]=1)   ≡   x[n] ⊕ x[n-1]
```

Met andere woorden: er is precies dan een flank (van welk type dan ook) wanneer de huidige en vorige waarde van elkaar verschillen. De code splitst dit in twee takken omdat Note On en Note Off verschillend gedrag triggeren, maar de onderliggende logica is deze XOR-relatie.

## 4. Modulation Control: een additief offsetmodel

De handleiding beschrijft dit als: "you can add or subtract an offset of up to 100 to or from the parameter values that have already been set". Wiskundig is dit een **affiene transformatie** van de doelparameter `p`:

```
p'(t) = p_basis + m(t) · s
```

waarbij `m(t) ∈ [−100, 100]` het inkomende MIDI-modulatiesignaal is (na schaling), en `s` een schaalfactor die aangeeft hoe gevoelig de betreffende bestemming (OSC1, OSC2, VCF of VCA) is voor modulatie. Het model is **lineair additief**, niet multiplicatief — dit in tegenstelling tot bijvoorbeeld de vibrato-modulatie in de VCO (die exponentieel/multiplicatief is, zie de VCO-README). Het verschil is fundamenteel:

- **Additieve modulatie** (hier): geschikt voor lineaire/perceptueel-lineaire parameters zoals filter-cutoff-offsets.
- **Multiplicatieve/exponentiële modulatie** (VCO-vibrato): noodzakelijk voor toonhoogte, omdat toonhoogte door het oor logaritmisch wordt waargenomen (zie VCO-README, sectie 1).

Dat het bereik symmetrisch is (−100 tot 100 in plaats van 0 tot 100) is een directe wiskundige consequentie van het feit dat een offset zowel positief als negatief moet kunnen zijn om een waarde zowel te kunnen verhogen als verlagen ten opzichte van de basisinstelling.

## 5. Samenvatting van de wiskundige structuur

`SynthCommon` bevat geen continue functies of afgeleiden — de kern bestaat uit:
1. Een **projectiefunctie** (clamp) die de invariant van elk veld bewaakt,
2. Een **eindige-toestandsautomaat** (flankdetectie) die momentgebeurtenissen omzet in acties op andere blokken,
3. Een **affien model** voor modulatie-offsets.

Dit in tegenstelling tot `LfoBlock` en `VcoBlock`, die beide continue signaalverwerking (faseaccumulatie, golfvormsynthese) bevatten.
