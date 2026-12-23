# Optional hromada boundaries

Enable **Межі громад / Hromada boundaries** in the Map screen's top-right
layer selector. It is independent of oblast boundaries, project markers and
regional financial columns, and works on the raster/satellite and MapLibre
backgrounds. Hover or tap a contour for its Ukrainian/English name and region.

## Provenance and limitations

- Provider: OCHA Ukraine, Humanitarian Data Exchange COD-AB.
- Primary metadata: https://data.humdata.org/dataset/cod-ab-ukr
- Machine-readable metadata: https://data.humdata.org/api/3/action/package_show?id=cod-ab-ukr
- GeoJSON archive: https://data.humdata.org/dataset/d23f529f-31e4-4021-a65b-13987e5cfb42/resource/329f4f3d-66e6-4e52-bc39-b06525b511cf/download/ukr_admin_boundaries.geojson.zip
- Source ADM3 validity: 11 November 2026; updated 18 December 2026.
- License: Creative Commons Attribution 3.0 IGO,
  https://creativecommons.org/licenses/by/3.0/igo/legalcode . Linked attribution
  appears on the map while the layer is enabled. Geometry has been modified
  for display (dissolved/simplified/rounded); it is not the original dataset.
- Original ADM3 member SHA256:
  `a94157f9cde463dd6b7fc98b757b1fbdb776a28a3186598128333d3a1e1bd97a`.

The source has 1,776 ADM3 pieces. HDX explicitly documents two Sevastopol pieces
with one government source ID in different ADM2 parents. These are dissolved
into one multipart geometry by that shared source code, leaving 1,775 distinct
source identities. Other country coverage is preserved, including Crimea.
This is OCHA's ADM3 cartography, **not** a new official count of legally
constituted hromadas, a cadastral survey or a statement about current control.
No OMS community KPIs or project-region relationships are changed by this layer.

The browser receives simplified contours at a nominal 120-metre tolerance,
with topology/shared boundaries preserved by mapshaper and small shapes kept.
These are schematic boundaries; do not use them for land/property decisions or
to claim a project's surveyed location. Boundary coordinates do not correct
any approximate project marker coordinates.

## Performance and lifecycle

The 48 MB source is reduced to ~5.2 MB GeoJSON (~1.38 MB gzip). Production
precompresses GeoJSON with gzip and Brotli using the existing static handler.
It is requested from OMS only when the checkbox is enabled, never at login or
default map startup. The browser retains the parsed geometry for repeat toggles;
only viewport-intersecting features are rendered on a shared Canvas pane.
Project markers and financial values stay above the community outlines.

Requests have a 30-second deadline and are cancelled when disabled. A localized
failure notice allows retry without blocking navigation or the existing map.
Labels update with UA/EN. No browser extent, project data or credentials are
sent to HDX or another boundary service at runtime.

## Reproduce the derived asset

The tools below are offline data-maintenance tools, not app dependencies:

1. Run `tools/fetch-hromada-source.py --output build/date-picker-test/ukraine-hromadas-source.geojson`.
   It retrieves only the ADM3 member through verified HTTP byte ranges and
   validates ZIP CRC, avoiding settlement polygons in the much larger archive.
2. Install pinned `mapshaper@0.8.26` under `build/map-data-tools`.
3. Run `node tools/build-hromada-map.cjs build/date-picker-test/ukraine-hromadas-source.geojson composeApp/src/webMain/resources/ukraine-hromadas.geojson`.
   Source date/checksum and source identity conflicts fail closed. A new snapshot
   requires reviewing those checks and updating this provenance explicitly.
4. Run `node --test tools/test-map-hromadas.cjs` and
   `node tools/test-map-hromadas-browser.cjs`. Both are included in CI.
