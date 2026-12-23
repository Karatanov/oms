/* Oblast overlays share the map's existing filtered cash projection. No API
 * requests or currency conversion are performed when a region is hovered. */
(function (root) {
    'use strict';
    const names = {
        'UA-05': 'Вінницька область', 'UA-07': 'Волинська область',
        'UA-09': 'Луганська область', 'UA-12': 'Дніпропетровська область',
        'UA-14': 'Донецька область', 'UA-18': 'Житомирська область',
        'UA-21': 'Закарпатська область', 'UA-23': 'Запорізька область',
        'UA-26': 'Івано-Франківська область', 'UA-30': 'місто Київ',
        'UA-32': 'Київська область', 'UA-35': 'Кіровоградська область',
        'UA-40': 'Севастополь', 'UA-43': 'Автономна Республіка Крим',
        'UA-46': 'Львівська область', 'UA-48': 'Миколаївська область',
        'UA-51': 'Одеська область', 'UA-53': 'Полтавська область',
        'UA-56': 'Рівненська область', 'UA-59': 'Сумська область',
        'UA-61': 'Тернопільська область', 'UA-63': 'Харківська область',
        'UA-65': 'Херсонська область', 'UA-68': 'Хмельницька область',
        'UA-71': 'Черкаська область', 'UA-74': 'Чернігівська область',
        'UA-77': 'Чернівецька область'
    };

    function summarize(projects) {
        const unique = new Map(projects.map(project => [project.id, project]));
        const result = new Map();
        for (const project of unique.values()) {
            // API amounts already include descendants. Never add their cash a
            // second time if a future view supplies parents and parts together.
            const seen = new Set([project.id]);
            let parentId = project.parentId, covered = false;
            while (parentId && unique.has(parentId) && !seen.has(parentId)) {
                covered = true; seen.add(parentId);
                parentId = unique.get(parentId).parentId;
            }
            if (covered) continue;
            const key = project.regionKey;
            const current = result.get(key) || { count: 0, cents: 0 };
            current.count++;
            current.cents = current.cents === null || !Number.isSafeInteger(project.disbursedEurCents)
                ? null : current.cents + project.disbursedEurCents;
            if (!Number.isSafeInteger(current.cents)) current.cents = null;
            result.set(key, current);
        }
        return result;
    }

    let map, boundaries, spending, language = () => 'uk', geometry, loading;
    let projects = [], errorControl;
    const uk = () => language() !== 'en';
    const boundaryStyle = { color: '#486b7d', weight: 1.5, opacity: .85, fillColor: '#69a7bd', fillOpacity: .035 };
    const text = (ua, en) => uk() ? ua : en;

    function render() {
        if (!geometry || !map) return;
        const totals = summarize(projects);
        boundaries.clearLayers(); spending.clearLayers();
        const amounts = [...totals.values()].map(value => value.cents).filter(Number.isFinite);
        const maximum = Math.max(1, ...amounts.map(Math.abs));
        const format = cents => new Intl.NumberFormat(uk() ? 'uk-UA' : 'en-GB', {
            style: 'currency', currency: 'EUR', maximumFractionDigits: 0
        }).format(cents / 100);
        L.geoJSON(geometry, {
            style: boundaryStyle,
            onEachFeature(feature, layer) {
                const key = names[feature.properties.shapeISO];
                const value = totals.get(key);
                const name = text(key, feature.properties.shapeName);
                const label = document.createElement('div');
                const title = document.createElement('strong');
                title.textContent = name;
                label.append(title);
                const details = document.createElement('div');
                details.textContent = `${text('Об’єктів', 'Facilities')}: ${value?.count || 0} · ` +
                    text('Виплати', 'Disbursed') + ': ' + (value?.cents == null ? '—' : format(value.cents));
                label.append(details);
                layer.bindTooltip(label, { sticky: true });
                layer.on('mouseover', () => layer.setStyle({ weight: 2.5, color: '#168cad', fillOpacity: .17 }));
                layer.on('mouseout', () => layer.setStyle(boundaryStyle));
                if (value && value.cents !== null) {
                    const point = layer.getBounds().getCenter();
                    const height = Math.max(3, Math.round(72 * Math.abs(value.cents) / maximum));
                    const bar = document.createElement('span');
                    bar.className = 'oms-map-spending-bar';
                    bar.style.height = height + 'px';
                    const symbol = L.marker(point, {
                        pane: 'oms-region-spending', keyboard: false,
                        icon: L.divIcon({ html: bar, className: 'oms-map-spending-symbol', iconSize: [18, height], iconAnchor: [9, height] })
                    }).bindTooltip(label.cloneNode(true)).bindPopup(label.cloneNode(true));
                    const amount = document.createElement('span');
                    amount.className = 'oms-map-spending-value';
                    amount.textContent = format(value.cents);
                    // Separate pane: every value stays in front of every bar
                    // and project marker, not only its own marker's children.
                    const caption = L.marker(point, {
                        pane: 'oms-region-spending-labels', interactive: false, keyboard: false,
                        icon: L.divIcon({ html: amount, className: 'oms-map-spending-value-anchor', iconSize: [0, 0], iconAnchor: [0, height + 8] })
                    });
                    L.layerGroup([symbol, caption]).addTo(spending);
                }
            }
        }).addTo(boundaries);
    }

    async function load() {
        if (loading || geometry) return;
        loading = true;
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 15000);
        try {
            const response = await fetch('ukraine-oblasts.geojson', { signal: controller.signal });
            if (!response.ok) throw new Error(`Oblast geometry: HTTP ${response.status}`);
            const data = await response.json();
            if (data.type !== 'FeatureCollection' || data.features?.length !== 27) throw new Error('Invalid oblast geometry');
            geometry = data;
            if (errorControl) { map.removeControl(errorControl); errorControl = null; }
            render();
        } catch (error) {
            console.error('OMS oblast boundaries unavailable', error);
            if (!errorControl) {
                errorControl = L.control({ position: 'bottomleft' });
                errorControl.onAdd = () => {
                    const retry = L.DomUtil.create('button', 'oms-map-geometry-retry');
                    retry.type = 'button';
                    retry.textContent = text('Межі не завантажено · Повторити', 'Boundaries unavailable · Retry');
                    L.DomEvent.disableClickPropagation(retry);
                    retry.addEventListener('click', () => load());
                    return retry;
                };
                errorControl.addTo(map);
            }
        } finally { clearTimeout(timer); loading = false; }
    }

    root.omsRegionMap = {
        attach(instance, getLanguage) {
            if (map) return;
            map = instance; language = getLanguage;
            // Bars sit above polygons; captions have their own foreground pane.
            map.createPane('oms-region-spending').style.zIndex = '450';
            const captions = map.createPane('oms-region-spending-labels');
            captions.style.zIndex = '625'; captions.style.pointerEvents = 'none';
            boundaries = L.layerGroup().addTo(map);
            spending = L.layerGroup();
            map.attributionControl.addAttribution('<a href="https://www.geoboundaries.org/">geoBoundaries</a> / <a href="https://www.openstreetmap.org/copyright">OSM · ODbL</a>');
            load();
        },
        overlays(projectLayer) {
            return boundaries ? {
                [text('Межі областей', 'Oblast boundaries')]: boundaries,
                [text('Виплати за областями, EUR', 'Disbursements by oblast, EUR')]: spending,
                ...(projectLayer ? { [text('Субпроєкти', 'Subprojects')]: projectLayer } : {})
            } : {};
        },
        update(value) { projects = value; render(); },
        summarize
    };
})(typeof window !== 'undefined' ? window : globalThis);
