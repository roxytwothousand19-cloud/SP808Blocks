/*
 * stepmod-control.js
 *
 * Interactie-laag voor svg/stepmodulator.svg. Niet gebouwd op het generieke
 * knob-control.js: de Step Modulator-UI bestaat uit vlakke knoppen (Trig,
 * Step Tempo, Step Note Type), een teller (EndStep) en 16 verticaal-
 * sleepbare stap-bars (StM1/StM2) — geen draaiknoppen/switches, dus het
 * bestaande knop-patroon past hier niet. Zelfde reden als waarom
 * oscilloscope.svg zijn eigen script heeft in plaats van knob-control.js
 * te hergebruiken.
 *
 * bridge.getStepModulator() levert het Java-blok (zie SynthWebBridge);
 * daarop wordt rechtstreeks aangeroepen wat nodig is — geen per-parameter
 * glue-code, net als bij de andere modules.
 *
 * MVP-routing (zie AudioEngine + README_StepMod.md): StM1 -> Filter
 * Cutoff, StM2 -> Filter Resonance. Vandaar dat ROW A/ROW B hier als
 * kale 0..127-waarden getoond en versleept worden, niet als notenamen —
 * de RST/TIE/notenaam-mapping is alleen zinvol zodra StM1/StM2 aan
 * VcoBlock's notenummer gekoppeld worden (nog niet gebouwd).
 */
(function () {
    'use strict';

    var STEP_DRAG_RANGE_PX = 150; // verticale sleepafstand (px) voor het volledige 0..127-bereik van één stap
    var BRIDGE_RETRY_MS = 100;
    var BRIDGE_RETRY_MAX = 50; // ~5 seconden

    var NOTE_LABEL_TO_VALUE = { 'Whole': '1/1', 'Half': '1/2', 'Quarter': '1/4', 'Eighth': '1/8' };

    // ---- Bridge-toegang (met retry, zelfde reden als knob-control.js:
    //      laadvolgorde t.o.v. index.xhtml is niet gegarandeerd) ------------

    function getBridge(callback, attemptsLeft) {
        var b;
        try {
            b = window.top.bridge;
        } catch (e) {
            b = undefined;
        }
        if (b) {
            callback(b);
            return;
        }
        if (attemptsLeft === undefined) {
            attemptsLeft = BRIDGE_RETRY_MAX;
        }
        if (attemptsLeft <= 0) {
            console.warn('stepmod-control: window.top.bridge niet gevonden, opgegeven na ' + BRIDGE_RETRY_MAX + ' pogingen.');
            return;
        }
        setTimeout(function () {
            getBridge(callback, attemptsLeft - 1);
        }, BRIDGE_RETRY_MS);
    }

    function withStepMod(callback) {
        getBridge(function (bridge) {
            var sm = bridge.getStepModulator ? bridge.getStepModulator() : null;
            if (!sm) {
                console.warn('stepmod-control: bridge.getStepModulator() niet beschikbaar.');
                return;
            }
            callback(sm);
        });
    }

    function clamp(v, min, max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- [STEP MOD] start/stop-knop -----------------------------------------

    window.stepModPress = function () {
        withStepMod(function (sm) {
            sm.pressStepMod();
            renderRunIndicator(sm.isRunning());
        });
    };

    function renderRunIndicator(running) {
        var rect = document.getElementById('stepmod-run-rect');
        var text = document.getElementById('stepmod-run-text');
        if (rect) {
            rect.setAttribute('fill', running ? '#7ba31c' : 'none');
        }
        if (text) {
            text.textContent = running ? 'STOP' : 'RUN';
        }
    }

    // ---- Discrete knoppengroepen (Trig / Step Tempo / Step Note Type) ------
    // Elke knop is een <g data-group="..." data-value="...">, met daarbinnen
    // één <rect> (highlight-vlak) en één <text>. Klikken zet de waarde op
    // Java én werkt de highlight van de hele groep in de DOM bij.

    function highlightGroup(groupName, activeValue) {
        var buttons = document.querySelectorAll('[data-group="' + groupName + '"]');
        for (var i = 0; i < buttons.length; i++) {
            var btn = buttons[i];
            var isActive = btn.getAttribute('data-value') === activeValue;
            var rect = btn.querySelector('rect');
            var text = btn.querySelector('text');
            if (rect) {
                rect.setAttribute('fill', isActive ? '#1b2e04' : 'none');
            }
            if (text) {
                text.setAttribute('fill', isActive ? '#7ba31c' : '#1b2e04');
            }
        }
    }

    window.stepModSetTrig = function (value) {
        withStepMod(function (sm) {
            sm.setTrig(value);
            highlightGroup('trig', value);
        });
    };

    window.stepModSetStepTempo = function (value) {
        withStepMod(function (sm) {
            sm.setStepTempoMode(value);
            highlightGroup('steptempo', value);
        });
    };

    window.stepModSetNoteType = function (label) {
        withStepMod(function (sm) {
            sm.setStepNoteValue(NOTE_LABEL_TO_VALUE[label] || '1/4');
            highlightGroup('notetype', label);
        });
    };

    // ---- EndStep teller (+/- knopjes) ---------------------------------------

    window.stepModEndStepDelta = function (delta) {
        withStepMod(function (sm) {
            sm.setEndStep(sm.getEndStep() + delta);
            renderEndStep(sm.getEndStep());
        });
    };

    function renderEndStep(value) {
        var label = document.getElementById('v-stepmod-endstep');
        if (label) {
            label.textContent = String(value);
        }
        var mode = document.getElementById('v-stepmod-mode');
        if (mode) {
            // Manual p.154 "Series Motion and Parallel Motion": omslag bij 8/9.
            mode.textContent = 'MODE: ' + (value > 8 ? '1x16 SERIES' : '2x8 PARALLEL');
        }
        var stepLength = document.getElementById('v-stepmod-steplength');
        if (stepLength) {
            stepLength.textContent = '>> ' + value + ' STEPS';
        }
    }

    // ---- 16 stapwaarden (StM1/StM2), verticaal sleepbaar --------------------

    function initStepCell(cell) {
        var row = cell.getAttribute('data-row');                    // 'a' (StM1) of 'b' (StM2)
        var step = parseInt(cell.getAttribute('data-step'), 10);    // 1-based, zoals StepModulatorBlock#setValueA/B
        var bar = cell.querySelector('.step-bar');
        var label = cell.querySelector('.step-label');
        var maxHeight = parseFloat(cell.getAttribute('data-max-height'));
        var baseline = parseFloat(cell.getAttribute('data-baseline'));

        var value = clamp(parseInt(label ? label.textContent : '0', 10) || 0, 0, 127);

        // Vaste label-y, net boven de onderkant (baseline) van de cel — nooit
        // gebaseerd op de bar-hoogte zelf. Bij een lage waarde is de bar maar
        // een paar pixels hoog; een label dat "in" zo'n bar zou moeten passen
        // viel dan letterlijk grotendeels op de kale LCD-achtergrond, met
        // lichtgroene tekst (#7ba31c) op een lichtgroen scherm — vrijwel
        // onleesbaar. Vandaar: vaste positie, en de kleur volgt of de bar op
        // die hoogte nog "aan" staat (lichte tekst op de donkere bar) of niet
        // (donkere tekst op de kale LCD-achtergrond) — altijd contrast.
        var labelY = baseline - 15;

        function render(v) {
            var h = (v / 127) * maxHeight;
            var barTop = baseline - h;
            if (bar) {
                bar.setAttribute('y', barTop);
                bar.setAttribute('height', Math.max(0, h));
            }
            if (label) {
                var insideBar = labelY >= barTop;
                label.setAttribute('y', labelY);
                label.setAttribute('fill', insideBar ? '#7ba31c' : '#1b2e04');
                label.textContent = String(v);
            }
        }

        function push(v) {
            withStepMod(function (sm) {
                if (row === 'a') {
                    sm.setValueA(step, v);
                } else {
                    sm.setValueB(step, v);
                }
            });
        }

        render(value);
        push(value); // mockup-waarde als startwaarde naar Java pushen, zelfde aanpak als knob-control.js

        var dragging = false;
        var startY = 0;
        var startValue = value;

        function onPointerMove(evt) {
            if (!dragging) {
                return;
            }
            var deltaY = startY - evt.clientY;
            var deltaVal = Math.round((deltaY / STEP_DRAG_RANGE_PX) * 127);
            value = clamp(startValue + deltaVal, 0, 127);
            render(value);
        }

        function onPointerUp(evt) {
            if (!dragging) {
                return;
            }
            dragging = false;
            try { cell.releasePointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.removeEventListener('pointermove', onPointerMove);
            document.removeEventListener('pointerup', onPointerUp);
            push(value);
        }

        cell.addEventListener('pointerdown', function (evt) {
            dragging = true;
            startY = evt.clientY;
            startValue = value;
            try { cell.setPointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.addEventListener('pointermove', onPointerMove);
            document.addEventListener('pointerup', onPointerUp);
            evt.preventDefault();
        });
    }

    // ---- Playhead: highlight de actieve stap, gepolld net als de
    //      oscilloscoop (oscilloscope.svg's requestAnimationFrame-lus). ------

    function renderPlayhead(currentStepZeroBased) {
        var cells = document.querySelectorAll('.step-cell');
        for (var i = 0; i < cells.length; i++) {
            var cell = cells[i];
            var stepZeroBased = parseInt(cell.getAttribute('data-step'), 10) - 1;
            var marker = cell.querySelector('.step-playhead');
            if (marker) {
                marker.setAttribute('opacity', (stepZeroBased === currentStepZeroBased) ? '1' : '0');
            }
        }
    }

    function pollStepModulator() {
        withStepMod(function (sm) {
            renderPlayhead(sm.getCurrentStep());
            renderRunIndicator(sm.isRunning());
        });
        requestAnimationFrame(pollStepModulator);
    }

    // ---- Initialisatie -------------------------------------------------------

    function initAll() {
        var cells = document.querySelectorAll('.step-cell');
        for (var i = 0; i < cells.length; i++) {
            initStepCell(cells[i]);
        }
        requestAnimationFrame(pollStepModulator);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initAll);
    } else {
        initAll();
    }
})();
