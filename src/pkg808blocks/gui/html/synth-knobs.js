// synth-knobs.js - Gedeelde logica voor Rotary Knobs & Sliders met Flowchart Styling
document.addEventListener("DOMContentLoaded", () => {
    // 1. AFHANDELING VAN DE ROTARY KNOBS
    const knobs = document.querySelectorAll(".svg-knob");
    knobs.forEach(knob => {
        const pointer = knob.querySelector(".knob-pointer");
        const valueDisplay = document.getElementById(knob.dataset.display);
        const min = parseFloat(knob.dataset.min);
        const max = parseFloat(knob.dataset.max);
        let currentValue = parseFloat(knob.dataset.value) || min;

        // Berekening hoek (270 graden rotatie-bereik: van -135 tot +135 graden)
        function updateKnobRotation(value) {
            const percentage = (value - min) / (max - min);
            const angle = -135 + (percentage * 270);
            pointer.setAttribute("transform", `rotate(${angle}, 30, 30)`);
            valueDisplay.textContent = Math.round(value);
            knob.dataset.value = value;
        }

        updateKnobRotation(currentValue);

        let startY = 0;
        let startValue = 0;

        function onKnobMove(e) {
            const clientY = e.touches ? e.touches[0].clientY : e.clientY;
            const deltaY = startY - clientY; // Omhoog slepen verhoogt de waarde
            const range = max - min;
            // Gevoeligheid: 150 pixels slepen voor het volledige bereik
            let newValue = startValue + (deltaY / 150) * range;
            newValue = Math.max(min, Math.min(max, newValue));
            updateKnobRotation(newValue);
            knob.dispatchEvent(new CustomEvent("change", { detail: { value: newValue } }));
        }

        function onKnobStop() {
            document.removeEventListener("mousemove", onKnobMove);
            document.removeEventListener("mouseup", onKnobStop);
            document.removeEventListener("touchmove", onKnobMove);
            document.removeEventListener("touchend", onKnobStop);
        }

        knob.addEventListener("mousedown", (e) => {
            startY = e.clientY;
            startValue = parseFloat(knob.dataset.value);
            document.addEventListener("mousemove", onKnobMove);
            document.addEventListener("mouseup", onKnobStop);
        });

        knob.addEventListener("touchstart", (e) => {
            startY = e.touches[0].clientY;
            startValue = parseFloat(knob.dataset.value);
            document.addEventListener("touchmove", onKnobMove, { passive: false });
            document.addEventListener("touchend", onKnobStop);
        });
    });

    // 2. AFHANDELING VAN DE STEP SLIDERS (Voor Mode / Waveform selecties)
    const sliders = document.querySelectorAll(".svg-slider");
    sliders.forEach(slider => {
        const track = slider.querySelector(".slider-track");
        const handle = slider.querySelector(".slider-handle");
        const valueDisplay = document.getElementById(slider.dataset.display);
        const options = slider.dataset.options ? slider.dataset.options.split(",") : null;

        function updateSliderPosition(value) {
            const trackHeight = 100; 
            const startY = 120;      
            const index = options.indexOf(value.toString());
            const percentage = index / (options.length - 1);
            
            valueDisplay.textContent = value;
            const newY = startY - (percentage * trackHeight);
            handle.setAttribute("cy", newY);
            slider.dataset.value = value;
        }

        updateSliderPosition(slider.dataset.value);

        function onSliderMove(e) {
            const clientY = e.touches ? e.touches[0].clientY : e.clientY;
            const rect = track.getBoundingClientRect();
            let percentage = (rect.bottom - clientY) / rect.height;
            percentage = Math.max(0, Math.min(1, percentage));
            const index = Math.round(percentage * (options.length - 1));
            updateSliderPosition(options[index]);
        }

        function onSliderStop() {
            document.removeEventListener("mousemove", onSliderMove);
            document.removeEventListener("mouseup", onSliderStop);
            document.removeEventListener("touchmove", onSliderMove);
            document.removeEventListener("touchend", onSliderStop);
        }

        slider.addEventListener("mousedown", (e) => {
            onSliderMove(e);
            document.addEventListener("mousemove", onSliderMove);
            document.addEventListener("mouseup", onSliderStop);
        });
    });
});
