---
title: "Steering must be decided on the screen, never by the game's left/right names"
author: Metavitae
date: 2026-11-11
branch: main
cost: { minutes: 23, tokens: 96523 }
id: l-b5743e9d
scope: repo
status: active
src: agent
touches:
  - app/build.gradle.kts
  - app/src/main/java/com/metavitae/impossiblerace/Models.kt
  - app/src/main/java/com/metavitae/impossiblerace/Scene.kt
  - app/src/main/java/com/metavitae/impossiblerace/TrackChoice.kt
  - engine/src/main/java/com/metavitae/impossiblerace/engine/Track.java
  - engine/src/test/java/com/metavitae/impossiblerace/engine/Tests.java
---

## Decided
A tap steers the ship toward the tapped side of the screen in every view. Each frame the main view's own camera decides which side of the screen the game's "left" is on.

## Tried and ruled out
- Mapping a tap straight to the game's left in chase/1st person (the 0.9 fix for a code-review finding): the game's "left" (+off, lane+1) shows on the screen's RIGHT in chase, so steering went backwards. The founder caught it twice.
- Measuring with whatever camera matrix was last set: the small window is drawn last, so that is the wrong camera.

## Watch out
Automatic tests drive with the autopilot and can't see this. T5/T13 now count "moved toward the tapped side" vs "the wrong way" from on-screen positions. Keep that check.
Event words like "Pulled left" use the game's names; they're turned into screen sides with onScreen().

In the code: RaceView.noteMainCamera / gameLeftOnScreenLeft / shipAcross / steerWrongWay; RaceActivity.onScreen.
