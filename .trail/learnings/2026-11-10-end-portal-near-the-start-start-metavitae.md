---
title: "End portal near the start: start mid-board and keep the best of 3 tracks, not steering home"
author: Metavitae
date: 2026-11-10
branch: main
cost: { minutes: 28, tokens: 59474 }
id: l-ba1cbd52
scope: repo
status: active
src: agent
touches:
  - app/build.gradle.kts
  - app/src/main/java/com/metavitae/impossiblerace/RaceActivity.kt
  - engine/src/main/java/com/metavitae/impossiblerace/engine/Race.java
  - app/src/main/java/com/metavitae/impossiblerace/Scene.kt
  - app/src/main/java/com/metavitae/impossiblerace/TrackChoice.kt
  - engine/src/main/java/com/metavitae/impossiblerace/engine/Track.java
  - engine/src/test/java/com/metavitae/impossiblerace/engine/Tests.java
  - app/src/main/java/com/metavitae/impossiblerace/RaceView.kt
  - app/src/main/java/com/metavitae/impossiblerace/Sounds.kt
  - app/src/main/java/com/metavitae/impossiblerace/HomeActivity.kt
---

## Decided
Random tracks start in the middle of the board and Track.generate keeps the best of up to 3 made tracks (closest end portal), stopping early when one ends within 0.40 board. About 3 in 4 end close, the farthest ~0.66, never across the board. Boards are 1.4–2.5 times longer than wide.

## Tried and ruled out
- Steering the course home at the end (homing pieces): several seconds per track and frequent "stuck" failures on small boards.
- Keeping only tracks that end near the start (rejection): even slower, many failures on 1.25 boards.
- Ending on the bottom floor can't home: the start straight is on that floor and blocks the approach.

## Watch out
Track making costs ~0.4–1 s on the computer (more on a phone). The home screen makes it off the main thread; a test start in RaceActivity still does it on the main thread.

In the code: engine Track.generate / Track.Gen (HOME, EVERY, fastShare ≥ 0.70), TrackChoice.sizeX.
