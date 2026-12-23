# Ukraine administrative boundaries

`composeApp/src/webMain/resources/ukraine-oblasts.geojson` is the unmodified
simplified UKR ADM1 dataset published by geoBoundaries, boundary ID
`UKR-ADM1-14850775`, 27 units (24 oblasts, Crimea, Kyiv and Sevastopol).

- Metadata: https://www.geoboundaries.org/api/current/gbOpen/UKR/ADM1/
- Pinned source: https://www.geoboundaries.org/data/snapshots/1c423398df24ddf6e730b116567d2181c9782778d0459c3f3b76ca2f9f12b6bc/gbOpen/UKR/ADM1/geoBoundaries-UKR-ADM1_simplified.geojson
- Boundary year: 2017; source: OpenStreetMap / Wambacher.
- License: Open Data Commons Open Database License 1.0,
  https://opendatacommons.org/licenses/odbl/1-0/ .
- Attribution remains visible on the interactive map. Geometry is a schematic
  overview, not a cadastral survey or a statement of current control.

The optional expenditure columns use the same EUR cash projection as map
cards (W/TS/CSC). Only the visible facilities are aggregated. Parent roll-ups
and their children must not be counted together; missing conversions remain
unknown, not zero. Purple rectangular bars are distinct from teal project
clusters. Height is proportional to the absolute regional amount, with a
3px visibility minimum (zero still explicitly reads 0). Amount captions use a
separate foreground pane above bars and project markers, below popups/controls.
The independent Subprojects checkbox hides only project markers/clusters;
it does not change financial totals or active filters. Status legend follows
project-layer visibility.

Amount captions are now packed in screen space using their measured dimensions,
not fixed offsets for individual oblasts. Nearby labels (including Zakarpattia
and Ivano-Frankivsk) are moved to the nearest available position with a dashed
leader back to the unchanged bar. Placement is recomputed after pan, zoom,
resize, data refresh and overlay enablement. Labels for off-screen anchors are
not dragged into view; when a viewport physically cannot fit a caption it is
omitted, while the bar's hover/popup still exposes its complete value.
Tooltips explicitly use pane z-index 650, above clusters (600) and captions
(625); popups retain 700. This overrides the generic local pane fallback which
previously lowered tooltips to 400 even when the Leaflet stylesheet was loaded.

KM08_05 source geocoding (`db/seed/urp3_geocoding.json`) explicitly has
`matchLevel: settlement`, query Krasyliv, coordinates 49.6544431, 26.9709084.
Those coordinates are not a confirmed boiler-house location. The map warns
while this exact source point remains in use; replacing the point with
approved site GPS removes that warning. Do not substitute guessed coordinates.
