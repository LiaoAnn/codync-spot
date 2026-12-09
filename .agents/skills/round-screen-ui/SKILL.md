---
name: round-screen-ui
description: Use when designing or changing any screen, layout, text size or touch target for the Echo Spot's 480x480 round display, or when making or reading round screenshots.
---

# UI for a 480×480 round screen

- mdpi: **1 dp = 1 px**. The frame is 480×480 dp.
- The visible area is the **circle of radius 240** centred in the frame. **No safe area, no inset**
  (the owner's rule: the bezel is already thick). Use the full circle and fill it as much as
  possible; only the frame's corners, outside the circle, are lost.
- Shape content to the circle: rows can be wide through the middle and narrower near the top and
  bottom (at height y from the centre the visible width is `2 * sqrt(240² - y²)`). Prefer layouts
  that follow the circle (centred stacks, curved or tapered lists, round progress rings) over an
  inner square.
- The system status bar (top) and nav bar (bottom) are visible unless you hide them. Use full screen
  (immersive) for the bot view.
- Viewed from ~1 m away on a desk: body text ≥ 20 sp, titles ≥ 28 sp. Touch targets ≥ 64 dp.
- Avoid number input (keyboard bug). Prefer lists, big buttons, steppers, paste.
- Dark backgrounds (the panel is small and bright). High contrast.
- Low RAM: avoid large bitmaps; prefer vector drawables and simple Views.

## Round screenshots (any worktree, no device)
`./dev/round-shots` runs `RoundScreenshotTest` on the JVM (Robolectric, real Android graphics:
API 30, `w480dp-h480dp-round-mdpi`, `isScreenRound` true) and writes `screenshots/round/<name>.png`:
480×480, everything outside the radius-240 circle painted black, no inset. `./dev/check` runs it too.

- Add a test per new screen or state (empty list, many bots, busy, offline) with fake data; render a
  view with `RoundShot.capture(view, "<name>")`.
- Robolectric draws the app's own views. It does not draw the system bars, run animations, measure
  speed, or show ROM quirks: the real Spot is still the final check.

## Check every UI change
1. `./dev/round-shots`, then open each PNG and look: is anything important cut by the circle? Is
   space near the edge wasted?
2. On a machine on the tailnet: `./dev/install-spot` and `./dev/screenshot ui.png`, and look.
   On the shared dev pool the Spot is out of reach: say the real-Spot check is left to the owner.
3. Mention in your report what you saw.
