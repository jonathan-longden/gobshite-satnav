# Mouthy Maps (formerly Gobshite Sat Nav) — status tracker

_Last updated: 11 Dec 2026 — version 0.4.0 (Stages 1–4)_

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
  - 8 characters (Grumpy Cabbie, Your Nan, Driving Instructor, Hype Man, The Butler, Nervous Passenger, Football Commentator, Moody Teenager). No accents or regional impressions.
  - Comedy engine: Clean / Cheeky / Sweary / Unfiltered, dark-humour 0–3, frequency Off/Rare/Normal/Often,
    situations: journey start, chatter, over limit, camera, limit drop, traffic stop
    (+ missed turn, roadworks, arrival ready for Stages 4–5). Comedy muted while any warning is live.
  - Portrait and landscape layouts.
  - GitHub Actions workflow builds the APK and attaches it to a release.

- **Stage 4**
  - Destination search: UK postcodes (postcodes.io) and places/addresses (Photon, OpenStreetMap).
  - Car routing via Valhalla (FOSSGIS test server), up to 3 alternative routes on a preview screen.
  - Avoid motorways / avoid tolls (remembered).
  - Turn-by-turn: big turn panel (arrow, distance, instruction), British spoken distances
    ("In 300 yards…", "In half a mile…"), early warning at ~1 mile on fast roads.
  - Off-route detection and automatic recalculation (+ missed-turn quip).
  - ETA, remaining time and distance; arrival detection + arrival quip.
  - Heading-up tilted driving camera; overview camera for route preview.
  - Favourites (star any place) and recent journeys, stored on the phone.
  - Foreground service keeps navigation and voice running with the screen off.

## Outstanding
- Hands-free voice commands (e.g. "Hey, take me home") — not started.
- Lane guidance and junction views — not available from current data.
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
- Speed/camera warnings run in the background only while a route is active.
- Routing and search use free public test servers (fair use, no uptime guarantee). Must move to
  our own Valhalla/Photon before Play launch. Northern Ireland postcodes need a commercial licence.
- "Avoid motorways/tolls" is a strong preference, not an absolute ban, where no other route exists.
- Characters are about attitude and wording, not accents. Renamed to Mouthy Maps in v0.8 (app id io.github.jonathanlongden.mouthymaps).
