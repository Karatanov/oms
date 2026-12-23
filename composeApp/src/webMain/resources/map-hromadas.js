/* Optional community boundaries are local, lazy data. No visitor map extent
 * or project coordinates are transmitted to the source data provider. */
(function (root) {
    'use strict';
    const states = new WeakMap();
    root.omsHromadaMap = {
        attach(map, getLanguage) {
            if (states.has(map)) return;
            const text = (uk, en) => getLanguage() === 'en' ? en : uk;
            const pane = map.createPane('oms-hromada-boundaries');
            pane.style.zIndex = '420';
            const renderer = L.canvas({ pane: 'oms-hromada-boundaries', padding: .1 });
            let geometry, child, controller, generation = 0, notice;
            const clearNotice = () => { if (notice) { map.removeControl(notice); notice = null; } };
            const layer = L.Layer.extend({
                getAttribution() { return '<a href="https://data.humdata.org/dataset/cod-ab-ukr">OCHA/HDX · CC BY-IGO 3.0</a>'; },
                onAdd() {
                    const epoch = ++generation;
                    const active = () => epoch === generation && map.hasLayer(this);
                    const showNotice = failed => {
                        clearNotice();
                        notice = L.control({ position: 'bottomleft' });
                        notice.onAdd = () => {
                            const panel = L.DomUtil.create('div', 'oms-map-variant-notice');
                            panel.setAttribute('role', 'status');
                            panel.textContent = failed ? text('Не вдалося завантажити межі громад.', 'Community boundaries could not be loaded.')
                                : text('Завантажую межі громад…', 'Loading community boundaries…');
                            if (failed) {
                                const retry = document.createElement('button');
                                retry.type = 'button'; retry.textContent = text('Повторити', 'Retry');
                                retry.onclick = () => { map.removeLayer(this); this.addTo(map); };
                                panel.append(retry);
                            }
                            L.DomEvent.disableClickPropagation(panel); L.DomEvent.disableScrollPropagation(panel);
                            return panel;
                        };
                        notice.addTo(map);
                    };
                    const render = () => {
                        if (!active() || !geometry) return;
                        if (child) map.removeLayer(child);
                        const view = map.getBounds().pad(.12);
                        const visible = geometry.features.filter(feature => {
                            const [west, south, east, north] = feature.bbox;
                            return view.intersects([[south, west], [north, east]]);
                        });
                        child = L.geoJSON({ type: 'FeatureCollection', features: visible }, {
                            renderer, pane: 'oms-hromada-boundaries',
                            style: { color: '#9a5b18', weight: map.getZoom() >= 9 ? 1.2 : .65, opacity: .85, fillOpacity: .015 },
                            onEachFeature(feature, polygon) {
                                const properties = feature.properties;
                                const content = document.createElement('div');
                                const title = document.createElement('strong');
                                title.textContent = text(properties.nameUk, properties.nameEn);
                                const region = document.createElement('div');
                                region.textContent = text(properties.regionUk, properties.regionEn);
                                content.append(title, region);
                                polygon.bindTooltip(content, { sticky: true }).bindPopup(content.cloneNode(true));
                                polygon.on('mouseover', () => polygon.setStyle({ weight: 2, color: '#7c3e0a', fillOpacity: .09 }));
                                polygon.on('mouseout', () => polygon.setStyle({ weight: map.getZoom() >= 9 ? 1.2 : .65, color: '#9a5b18', fillOpacity: .015 }));
                            }
                        }).addTo(map);
                    };
                    this.render = render;
                    map.on('moveend', render);
                    if (geometry) { render(); return; }
                    showNotice(false);
                    const request = controller = new AbortController();
                    const timer = setTimeout(() => request.abort(), 30000);
                    fetch('ukraine-hromadas.geojson', { signal: request.signal })
                        .then(response => { if (!response.ok) throw new Error(`Hromadas: HTTP ${response.status}`); return response.json(); })
                        .then(data => {
                            if (data.type !== 'FeatureCollection' || !Array.isArray(data.features) || !data.features.length ||
                                data.features.some(feature => !Array.isArray(feature.bbox) || feature.bbox.length !== 4 || !feature.bbox.every(Number.isFinite))) {
                                throw new Error('Invalid hromada geometry');
                            }
                            if (!active()) return;
                            geometry = data; clearNotice(); render();
                        }).catch(error => {
                            if (!active()) return;
                            console.warn('OMS hromada boundaries unavailable', error); showNotice(true);
                        }).finally(() => clearTimeout(timer));
                },
                onRemove() {
                    ++generation; controller?.abort(); clearNotice();
                    map.off('moveend', this.render);
                    if (child) { map.removeLayer(child); child = null; }
                    if (map.hasLayer(renderer)) map.removeLayer(renderer);
                }
            });
            states.set(map, { layer: new layer(), getLanguage });
        },
        overlays(map) {
            const state = states.get(map);
            if (state && map.hasLayer(state.layer)) state.layer.render?.();
            return state ? { [state.getLanguage() === 'en' ? 'Hromada boundaries' : 'Межі громад']: state.layer } : {};
        }
    };
})(window);
