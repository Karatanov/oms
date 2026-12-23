# Switchable map variants

The Map screen's top-right **Map layers / Шари карти** control now offers:

1. OpenStreetMap — existing raster map.
2. Satellite — existing Esri World Imagery layer.
3. MapLibre — Standard (`liberty`).
4. MapLibre — Light (`positron`).
5. MapLibre — Dark (`dark`).

The last three are actual vector renderings, using MapLibre **GL JS** inside
Leaflet via the officially documented bridge; they are not the experimental
MapLibre Compose web target, and are not three separate application screens.
Leaflet keeps the existing viewport, selected project popup, markers/clusters,
filters, fullscreen controls, administrative boundaries and financial overlay.
Changing the background does not request or mutate the OMS dataset.

## Loading and fallback

- The small adapter is local. The MapLibre library, worker and stylesheet are
  fetched **only after selecting a vector background**, never during login or
  default raster-map startup. No Compose/Gradle dependency has been added.
- Library assets use pinned versions and two CDN mirrors (jsDelivr / UNPKG):
  MapLibre GL JS `6.23.1` (BSD-3-Clause) and
  `@maplibre/maplibre-gl-leaflet` `0.1.4` (ISC, declares MapLibre 6 support).
- Styles, vector tiles, glyphs and sprites are served by OpenFreeMap. Required
  OpenFreeMap / OpenMapTiles / OpenStreetMap attribution stays visible in the
  existing Leaflet attribution area.
- Resource loads are bounded; overall vector initialization has a 45-second
  deadline. Missing WebGL or an unavailable provider restores the existing
  standard map, without resetting marker data or popup, with a UA/EN notice
  and Retry action. Switching away invalidates an in-flight selection, so a
  late response cannot replace the newly selected background.
- Removed vector layers dispose their MapLibre instance, canvas and worker
  references through the bridge. No global security/CSP settings were weakened.
- External basemap providers receive normal basemap requests, not OMS project
  records, inspection files, finance values, authentication tokens or credentials.

## Verification

`node tools/test-map-variants-browser.cjs` runs the actual Leaflet and pinned
MapLibre renderer/worker with controlled styles. It checks lazy loading, three
styles, retained viewport/popup, repeated removal, provider failure, retry,
localized controls and mobile resize. Run with `OMS_MAP_TEST_NO_WEBGL=1` to
exercise real WebGL-constructor failure, not a simulated success. Both are in CI.

Optional `OMS_MAP_VARIANTS_LIVE=1` also loads real OpenFreeMap geometry, fonts
and tiles and writes `build/map-variants-browser/live-maplibre.png`. That check
passed locally; it is separate from checking the deployed OMS application.

References:
- https://openfreemap.org/quick_start/
- https://maplibre.org/maplibre-gl-js/docs/
- https://www.npmjs.com/package/@maplibre/maplibre-gl-leaflet
