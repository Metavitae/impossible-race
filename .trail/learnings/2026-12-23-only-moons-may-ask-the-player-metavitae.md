---
title: Only Moons may ask the player for a speed; ramps always land
author: Metavitae
date: 2026-12-23
branch: main
cost: { minutes: 1, tokens: 1761 }
id: l-07b0a2ae
scope: repo
status: active
src: agent
touches:
  - engine/src/main/java/com/metavitae/impossiblerace/engine/Track.java
  - app/src/main/java/com/metavitae/impossiblerace/Link.kt
---

## Decided
The founder (Dec 23) found himself watching ramp and Moon speeds instead of using rewards and weapons. Ramps now always land at any speed (the right speed gives a small push); at most one Moon a lap, always full speed, many straight up with half a roll; each Sun does one single thing to the race.
## Tried and ruled out
Speed signs and voice warnings on every ramp: minding ramps and Moons took 22% of a race on average, up to 41%. Now about 7%.
## Watch out
Do not add new things that demand a speed or a warning banner. Races saved before 0.65 replay on tracks made by the old rules.
In the code: `engine/src/main/java/com/metavitae/impossiblerace/engine/Track.java` (`pullUp`, `RULES` = 2, 1 = old), `engine/src/main/java/com/metavitae/impossiblerace/engine/Climate.java`, `app/src/main/java/com/metavitae/impossiblerace/Link.kt` (flag 8).
