/*
 * knob-control.js
 *
 * Generieke interactie-laag voor de SP-808/MV-8800-mockup-SVG's. Dit
 * script wordt vanuit elke block-SVG zelf ingeladen (common-screen.svg,
 * vco.svg, vcf.svg, vca.svg, lfo.svg, delay.svg, chofln.svg) - NIET vanuit
 * index.xhtml, omdat elke SVG via <object type="image/svg+xml"> een eigen,
 * geïsoleerde browsing context krijgt waar muis/pointer-events van de
 * ouderdocument niet doorheen bubbelen.
 *
 * Elke interactieve control is een <g> met:
 *   - een id (bv. "vco-osc1-width")
 *   - data-param="<Naam>"           -> roept "set<Naam>" aan op het juiste block
 *   - data-min/data-max             -> continue numerieke knop, OF
 *   - data-values="A,B,C"           -> discrete lijst (knop met "detents", of
 *                                       switch als er precies twee waarden zijn)
 *   - optioneel data-block="<prefix>" om het block te overriden dat normaal
 *     uit het eerste deel van het id (voor de eerste "-") wordt afgeleid.
 *
 * De huidige waarde/index wordt bij het opstarten afgelezen van het
 * bijbehorende <text id="v-<control-id>">-element, zodat de statische
 * mockup-waarden uit de SVG niet stilzwijgend worden overschreven, en die
 * waarde wordt één keer naar Java gepusht zodat de state daar klopt.
 *
 * bridge.get<Prefix>() (bv. bridge.getVco()) levert het Java-blok; daarop
 * wordt "set" + data-param aangeroepen. Enum-getypeerde setters hebben aan
 * de Java-kant een String-overload nodig (de JS/Java-bridge van JavaFX kan
 * geen eigen enum-types automatisch omzetten) - booleans en getallen
 * marshallen wel automatisch.
 */
(function () {
    'use strict';

    var DRAG_RANGE_PX = 200;   // verticale sleepafstand (px) voor het volledige bereik van een continue knop
    var STEP_PX = 28;          // verticale sleepafstand (px) per stap van een lijst-knop
    var KNOB_MIN_ANGLE = -135;
    var KNOB_MAX_ANGLE = 135;
    var BRIDGE_RETRY_MS = 100;
    var BRIDGE_RETRY_MAX = 50; // ~5 seconden

    // ---- Bridge-toegang (met retry, want laadvolgorde t.o.v. index.xhtml
    //      is niet gegarandeerd) --------------------------------------------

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
            console.warn('knob-control: window.top.bridge niet gevonden, opgegeven na ' + BRIDGE_RETRY_MAX + ' pogingen.');
            return;
        }
        setTimeout(function () {
            getBridge(callback, attemptsLeft - 1);
        }, BRIDGE_RETRY_MS);
    }

    function blockPrefix(group) {
        var explicit = group.getAttribute('data-block');
        if (explicit) {
            return explicit;
        }
        var id = group.id || '';
        var dash = id.indexOf('-');
        return dash === -1 ? id : id.substring(0, dash);
    }

    function getBlockObject(bridge, prefix) {
        var getterName = 'get' + prefix.charAt(0).toUpperCase() + prefix.slice(1);
        var fn = bridge[getterName];
        if (typeof fn !== 'function') {
            console.warn('knob-control: onbekend block-prefix "' + prefix + '" (verwacht bridge.' + getterName + '()).');
            return null;
        }
        return bridge[getterName]();
    }

    function callSetter(prefix, dataParam, value) {
        getBridge(function (bridge) {
            var target = getBlockObject(bridge, prefix);
            if (!target) {
                return;
            }
            var setterName = 'set' + dataParam;
            var fn = target[setterName];
            if (typeof fn !== 'function') {
                console.warn('knob-control: setter "' + setterName + '" niet gevonden op block "' + prefix + '".');
                return;
            }
            target[setterName](value);
        });
    }

    // ---- Hulpfuncties -------------------------------------------------------

    function normalize(text) {
        return String(text).replace(/\s+/g, '').toLowerCase();
    }

    function findValueIndex(values, text) {
        var norm = normalize(text);
        for (var i = 0; i < values.length; i++) {
            if (normalize(values[i]) === norm) {
                return i;
            }
        }
        return -1;
    }

    function parseNumericDisplay(text) {
        var m = String(text).match(/^(-?\d+(?:\.\d+)?)(.*)$/);
        if (!m) {
            return { value: 0, suffix: '' };
        }
        return { value: parseFloat(m[1]), suffix: m[2] };
    }

    function angleForFraction(fraction) {
        return KNOB_MIN_ANGLE + fraction * (KNOB_MAX_ANGLE - KNOB_MIN_ANGLE);
    }

    function clamp(v, min, max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- Continue knoppen (data-min / data-max) ------------------------------

    function initContinuousKnob(group, knobEl, labelEl) {
        var prefix = blockPrefix(group);
        var dataParam = group.getAttribute('data-param');
        var min = parseFloat(group.getAttribute('data-min'));
        var max = parseFloat(group.getAttribute('data-max'));
        var pointerEl = knobEl.querySelector('.knob-pointer');

        var initial = labelEl ? parseNumericDisplay(labelEl.textContent) : { value: min, suffix: '' };
        var suffix = initial.suffix;
        var value = clamp(isNaN(initial.value) ? min : initial.value, min, max);

        function render(v) {
            if (pointerEl) {
                var fraction = (max === min) ? 0 : (v - min) / (max - min);
                pointerEl.setAttribute('transform', 'rotate(' + angleForFraction(fraction) + ')');
            }
            if (labelEl) {
                labelEl.textContent = Math.round(v) + suffix;
            }
        }

        render(value);
        callSetter(prefix, dataParam, Math.round(value));

        var dragging = false;
        var startY = 0;
        var startValue = value;

        function onPointerMove(evt) {
            if (!dragging) {
                return;
            }
            var deltaY = startY - evt.clientY;
            var fraction = clamp(((startValue - min) / (max - min)) + (deltaY / DRAG_RANGE_PX), 0, 1);
            value = min + fraction * (max - min);
            render(value);
        }

        function onPointerUp(evt) {
            if (!dragging) {
                return;
            }
            dragging = false;
            try { knobEl.releasePointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.removeEventListener('pointermove', onPointerMove);
            document.removeEventListener('pointerup', onPointerUp);
            callSetter(prefix, dataParam, Math.round(value));
        }

        knobEl.addEventListener('pointerdown', function (evt) {
            dragging = true;
            startY = evt.clientY;
            startValue = value;
            try { knobEl.setPointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.addEventListener('pointermove', onPointerMove);
            document.addEventListener('pointerup', onPointerUp);
            evt.preventDefault();
        });
    }

    // ---- Lijst-knoppen (data-values, getekend als .ctrl-knob) ----------------

    function initListKnob(group, knobEl, labelEl, values) {
        var prefix = blockPrefix(group);
        var dataParam = group.getAttribute('data-param');
        var pointerEl = knobEl.querySelector('.knob-pointer');

        var index = labelEl ? findValueIndex(values, labelEl.textContent) : 0;
        if (index === -1) {
            index = 0;
        }

        function render(i) {
            if (pointerEl) {
                var fraction = (values.length <= 1) ? 0 : i / (values.length - 1);
                pointerEl.setAttribute('transform', 'rotate(' + angleForFraction(fraction) + ')');
            }
            if (labelEl) {
                labelEl.textContent = values[i];
            }
        }

        render(index);
        callSetter(prefix, dataParam, values[index]);

        var dragging = false;
        var startY = 0;
        var startIndex = index;

        function onPointerMove(evt) {
            if (!dragging) {
                return;
            }
            var deltaY = startY - evt.clientY;
            var steps = Math.round(deltaY / STEP_PX);
            var newIndex = clamp(startIndex + steps, 0, values.length - 1);
            if (newIndex !== index) {
                index = newIndex;
                render(index);
            }
        }

        function onPointerUp(evt) {
            if (!dragging) {
                return;
            }
            dragging = false;
            try { knobEl.releasePointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.removeEventListener('pointermove', onPointerMove);
            document.removeEventListener('pointerup', onPointerUp);
            callSetter(prefix, dataParam, values[index]);
        }

        knobEl.addEventListener('pointerdown', function (evt) {
            dragging = true;
            startY = evt.clientY;
            startIndex = index;
            try { knobEl.setPointerCapture(evt.pointerId); } catch (e) { /* niet elke browser ondersteunt dit */ }
            document.addEventListener('pointermove', onPointerMove);
            document.addEventListener('pointerup', onPointerUp);
            evt.preventDefault();
        });
    }

    // ---- Switches (data-values met precies twee waarden) ---------------------

    function initSwitch(group, switchEl, labelEl, values) {
        var prefix = blockPrefix(group);
        var dataParam = group.getAttribute('data-param');
        var track = switchEl.querySelector('.switch-track');
        var thumb = switchEl.querySelector('.switch-thumb');
        var isBoolean = values.length === 2 && normalize(values[0]) === 'off' && normalize(values[1]) === 'on';

        var index = labelEl ? findValueIndex(values, labelEl.textContent) : 0;
        if (index === -1) {
            index = 0;
        }

        var horizontal = true;
        var trackW = 0, trackH = 0, thumbR = 0;
        if (track) {
            trackW = parseFloat(track.getAttribute('width')) || 0;
            trackH = parseFloat(track.getAttribute('height')) || 0;
            horizontal = trackW >= trackH;
        }
        if (thumb) {
            thumbR = parseFloat(thumb.getAttribute('r')) || 0;
        }

        function currentValue(i) {
            return isBoolean ? (i === 1) : values[i];
        }

        function render(i) {
            if (thumb) {
                var lo = thumbR;
                var hi = (horizontal ? trackW : trackH) - thumbR;
                var pos = (i === 0) ? lo : hi;
                thumb.setAttribute(horizontal ? 'cx' : 'cy', pos);
            }
            if (labelEl) {
                labelEl.textContent = values[i];
            }
        }

        render(index);
        callSetter(prefix, dataParam, currentValue(index));

        switchEl.style.cursor = 'pointer';
        switchEl.addEventListener('pointerdown', function (evt) {
            index = (index === 0) ? 1 : 0;
            render(index);
            callSetter(prefix, dataParam, currentValue(index));
            evt.preventDefault();
        });
    }

    // ---- Initialisatie: doorloop alle controls in dit SVG-document ----------

    function initAll() {
        var groups = document.querySelectorAll('[data-param]');
        for (var i = 0; i < groups.length; i++) {
            var group = groups[i];
            var dataParam = group.getAttribute('data-param');
            if (!dataParam) {
                continue;
            }

            var labelEl = document.getElementById('v-' + group.id);
            var valuesAttr = group.getAttribute('data-values');
            var knobEl = group.querySelector('.ctrl-knob');
            var switchEl = group.querySelector('.ctrl-switch');

            if (valuesAttr) {
                var values = valuesAttr.split(',');
                if (switchEl) {
                    initSwitch(group, switchEl, labelEl, values);
                } else if (knobEl) {
                    initListKnob(group, knobEl, labelEl, values);
                } else if (labelEl) {
                    // Geen getekende control (bv. Ring Mod Source: nog geen
                    // knop-artwork) - stuur wel de weergegeven waarde naar
                    // Java, zodat de state alvast klopt met wat er staat.
                    var idx = findValueIndex(values, labelEl.textContent);
                    callSetter(blockPrefix(group), dataParam, values[idx === -1 ? 0 : idx]);
                }
            } else if (group.hasAttribute('data-min') && group.hasAttribute('data-max')) {
                if (knobEl) {
                    initContinuousKnob(group, knobEl, labelEl);
                }
            }
        }
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initAll);
    } else {
        initAll();
    }
})();
