/* Optional vector basemaps. Leaflet retains the viewport, project layers and
 * open popup; MapLibre renders only the background, loaded on first selection. */
(function (root) {
    'use strict';
    const version = '6.23.1', bridgeVersion = '0.1.4';
    const mirrors = ['https://cdn.jsdelivr.net/npm/', 'https://unpkg.com/'];
    const styles = {
        liberty: ['Стандартна', 'Standard'],
        positron: ['Світла', 'Light'],
        dark: ['Темна', 'Dark']
    };
    let runtime;
    const maps = new WeakMap();
    function bounded(promise, milliseconds = 15000) {
        let timer;
        return Promise.race([promise, new Promise((_, reject) => {
            timer = setTimeout(() => reject(new Error('Vector map resource timed out')), milliseconds);
        })]).finally(() => clearTimeout(timer));
    }
    async function firstMirror(load) {
        let error;
        for (const base of mirrors) {
            try { return await bounded(load(base)); } catch (failure) { error = failure; }
        }
        throw error;
    }
    function script(url) {
        return new Promise((resolve, reject) => {
            const element = document.createElement('script');
            element.src = url; element.async = true;
            const timer = setTimeout(() => { element.remove(); reject(new Error('Vector map bridge timed out')); }, 15000);
            element.onload = () => { clearTimeout(timer); resolve(); };
            element.onerror = () => { clearTimeout(timer); element.remove(); reject(new Error('Vector map bridge unavailable')); };
            document.head.appendChild(element);
        });
    }
    function stylesheet(url) {
        return new Promise((resolve, reject) => {
            if (document.querySelector(`link[href="${url}"]`)) return resolve();
            const element = document.createElement('link');
            element.rel = 'stylesheet'; element.href = url;
            const timer = setTimeout(() => { element.remove(); reject(new Error('Vector map stylesheet timed out')); }, 15000);
            element.onload = () => { clearTimeout(timer); resolve(); };
            element.onerror = () => { clearTimeout(timer); element.remove(); reject(new Error('Vector map stylesheet unavailable')); };
            document.head.appendChild(element);
        });
    }
    function ensureRuntime() {
        if (root.L.maplibreGL) return Promise.resolve();
        if (!runtime) runtime = (async () => {
            const [module] = await Promise.all([
                firstMirror(base => import(`${base}maplibre-gl@${version}/dist/maplibre-gl.mjs`)),
                firstMirror(base => stylesheet(`${base}maplibre-gl@${version}/dist/maplibre-gl.css`))
            ]);
            root.maplibregl = module;
            await firstMirror(base => script(`${base}@maplibre/maplibre-gl-leaflet@${bridgeVersion}/leaflet-maplibre-gl.js`));
            if (!root.L.maplibreGL) throw new Error('Vector map bridge did not initialize');
        })().catch(error => { runtime = null; throw error; });
        return runtime;
    }

    root.omsMapVariants = {
        attach(map, fallback, getLanguage) {
            if (maps.has(map)) return;
            const english = () => getLanguage() === 'en';
            const text = (uk, en) => english() ? en : uk;
            let notice;
            function clearNotice() { if (notice) { map.removeControl(notice); notice = null; } }
            function showNotice(failed, retry) {
                clearNotice();
                notice = L.control({ position: 'bottomleft' });
                notice.onAdd = () => {
                    const panel = L.DomUtil.create('div', 'oms-map-variant-notice');
                    panel.setAttribute('role', 'status');
                    panel.textContent = failed
                        ? text('Векторна карта недоступна. Увімкнено звичайну карту.', 'Vector map unavailable. Standard map restored.')
                        : text('Завантажую векторну карту…', 'Loading vector map…');
                    if (failed) {
                        const button = document.createElement('button');
                        button.type = 'button'; button.textContent = text('Повторити', 'Retry');
                        button.onclick = () => { map.removeLayer(fallback); retry.addTo(map); };
                        panel.append(button);
                        const dismiss = document.createElement('button');
                        dismiss.type = 'button'; dismiss.textContent = '×';
                        dismiss.setAttribute('aria-label', text('Закрити', 'Close'));
                        dismiss.onclick = clearNotice;
                        panel.append(dismiss);
                    }
                    L.DomEvent.disableClickPropagation(panel);
                    L.DomEvent.disableScrollPropagation(panel);
                    return panel;
                };
                notice.addTo(map);
            }
            const VectorLayer = L.Layer.extend({
                initialize(style) { this.styleName = style; this.epoch = 0; },
                onAdd(owner) {
                    const epoch = ++this.epoch;
                    const active = () => this.epoch === epoch && owner.hasLayer(this);
                    showNotice(false);
                    const fail = error => {
                        if (!active()) return;
                        console.warn('OMS vector basemap unavailable', error);
                        owner.removeLayer(this);
                        fallback.addTo(owner);
                        showNotice(true, this);
                    };
                    this.deadline = setTimeout(() => fail(new Error('Vector map initialization timed out')), 45000);
                    ensureRuntime().then(() => {
                        if (!active()) return;
                        const child = this.child = L.maplibreGL({
                            style: `https://tiles.openfreemap.org/styles/${this.styleName}`,
                            interactive: false,
                            attributionControl: { customAttribution: '<a href="https://openfreemap.org/">OpenFreeMap</a> · <a href="https://openmaptiles.org/">OpenMapTiles</a> · © <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>' }
                        });
                        // A rejected WebGL constructor can leave the bridge with
                        // a container but no GL instance. Still allow safe removal.
                        const remove = child.onRemove;
                        child.onRemove = function (target) {
                            if (this.getMaplibreMap()) remove.call(this, target);
                            else this.getContainer()?.remove();
                        };
                        child.addTo(owner);
                        const gl = child.getMaplibreMap();
                        gl.once('load', () => {
                            if (!active()) return;
                            this.ready = true;
                            clearTimeout(this.deadline); clearNotice();
                        });
                        gl.on('error', event => {
                            // A single missing tile/glyph must not discard an
                            // otherwise usable map. Initialization has a deadline.
                            if (!this.ready && !event.sourceId && !event.tile) fail(event.error);
                        });
                    }).catch(fail);
                },
                onRemove(owner) {
                    ++this.epoch; this.ready = false;
                    clearTimeout(this.deadline); clearNotice();
                    if (this.child) { owner.removeLayer(this.child); this.child = null; }
                }
            });
            maps.set(map, { layers: Object.keys(styles).map(style => [style, new VectorLayer(style)]), english });
        },
        layers(map) {
            const state = maps.get(map);
            return state ? Object.fromEntries(state.layers.map(([style, layer]) =>
                [`MapLibre — ${styles[style][state.english() ? 1 : 0]}`, layer])) : {};
        }
    };
})(window);
