---
title: "Loop tracks close with a turn-straight-turn route, and come down to floor 1 inside the main track maker"
author: Metavitae
date: 2026-11-11
branch: main
cost: { minutes: 30, tokens: 111082 }
id: l-7b2c0534
scope: repo
status: active
src: agent
touches:
  - app/build.gradle.kts
  - app/src/main/java/com/metavitae/impossiblerace/HomeActivity.kt
---

## Decided
Some random tracks (about 45% try, about 37% succeed) close into a loop with no portal. The end runs exactly into the start line at heading 0.
Getting back to floor 1 happens in the main piece loop (it can undo pieces), late in the lap (after 75% of the target length), not as a separate step afterwards.
The final join is a Dubins-style turn, straight, turn (radii 16/20/26 cm, both turn directions), shortest route that passes the clearance check.
Loop tracks get 70% of the normal target length, to leave room on the board for the way back.

## Tried and ruled out
- Two arcs (a biarc) into the start: 3/40 loops; usually too tight or blocked.
- Coming down to floor 1 as a separate step after the lap: most failures (no room for a dive/spiral on a full board).

## Watch out
Any change to the track maker re-rolls all 30 planet tracks (seeds 1001–1030); the engine checks cover them driving 2 laps.
The gust check needs a long run (240 s): it only fires when the ship crosses the gust line while it blows.

In the code: engine Track.java Gen.closeLoop / join / turn / link / placeField; Track.closed, fieldS0/fieldS1; Scene.kt skips portals when closed and draws asteroids.
