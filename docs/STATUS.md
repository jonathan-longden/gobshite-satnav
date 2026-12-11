# Gobshite Sat Nav — status tracker

_Last updated: 11 Dec 2026 — version 0.3.0 (Stages 1–3)_

## Completed
- **Stage 1** — research, architecture, providers, costs (see the Stage 1 doc).
- **Stage 2** — Kotlin + Jetpack Compose project, dark premium theme, location permission flow,
  main menu (8 items + About), settings saved with DataStore, keep-screen-on.
- **Stage 3**
  - Live MapLibre map, OpenFreeMap Liberty (day) / Dark (night) styles, auto night 7pm–7am.
  - Real GPS via Fused Location; GPS puck follows you; re-centre button.
  - Big current-speed readout (mph); turns red when over the limit + tolerance.
  - Road speed limit from OpenStreetMap, labelled **Signed / National limit (car) / Unknown**. Never guessed.
  - Road name/number of the matched road.
  - Fixed speed cameras from OSM shown on map; card + spoken warning when one is ahead (≈550 m).
  - Spoken limit-change and over-limit warnings.
  - Voice engine: provider interface + Android TTS (best offline en-GB voice), priority queue
    (Safety > Navigation > Comedy; comedy never interrupts).
  - 12 personalities with honest "script style, not authentic accent" labelling.
  - Comedy engine: Clean / Cheeky / Sweary / Unfiltered, dark-humour 0–3, frequency Off/Rare/Normal/Often,
    situations: journey start, chatter, over limit, camera, limit drop, traffic stop
    (+ missed turn, roadworks, arrival ready for Stages 4–5). Comedy muted while any warning is live.
  - Portrait and landscape layouts.
  - GitHub Actions workflow builds the APK and attaches it to a release.

## Outstanding
- Stage 4: postcode/place search, routing, turn-by-turn, reroute, ETA, distance, alternatives,
  avoid motorways/tolls, favourites, recent journeys, background foreground-service.
- Stage 5: average-speed zones, roadworks (Street Manager), closures (National Highways), traffic,
  hazard & police reports backend.
- Stage 6–7: more lines per personality, journey-length commentary, optional premium voice provider.
- Stage 8–9: testing on device, performance, signed release build, Play listing & policies.

## Known limitations
- Compiles cleanly (GitHub Actions build 3, 11 Dec 2026) but **not yet tested on a real phone or a real drive**.
- Debug APK is ~52 MB because it includes map engine libraries for every phone chip type; release builds will be split.
- OSM limits and cameras are community data — incomplete in places; mobile cameras not covered.
- Public Overpass API is fair-use: fine for testing, must be replaced before public launch.
- Speed is GPS speed; can differ slightly from the car's speedo.
- Warnings only work while the app is on screen (no background service until Stage 4).
- Personalities are wording styles on a standard UK voice, not real regional accents.
