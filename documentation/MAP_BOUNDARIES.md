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

The optional expenditure bubbles use the same EUR cash projection as map
cards (W/TS/CSC). Only the visible facilities are aggregated. Parent roll-ups
and their children must not be counted together; missing conversions remain
unknown, not zero. Bubble area is proportional to the amount.

KM08_05 source geocoding (`db/seed/urp3_geocoding.json`) explicitly has
`matchLevel: settlement`, query Krasyliv, coordinates 49.6544431, 26.9709084.
Those coordinates are not a confirmed boiler-house location. The map warns
while this exact source point remains in use; replacing the point with
approved site GPS removes that warning. Do not substitute guessed coordinates.
