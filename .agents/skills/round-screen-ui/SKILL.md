---
name: round-screen-ui
description: Use when designing or changing any screen, layout, text size, colour, animation or touch target for the Echo Spot's 480x480 round display, when hiding the system bars (immersive mode), or when making or reading round screenshots.
---

# UI for a 480×480 round screen

## The circle
- mdpi: **1 dp = 1 px**. The frame is 480×480 dp.
- The visible area is the **circle of radius 240** centred in the frame. **No safe area, no inset**
  (the owner's rule: the bezel is already thick). Use the full circle and fill it as much as
  possible; only the frame's corners, outside the circle, are lost.
- Shape content to the circle: rows can be wide through the middle and narrower near the top and
  bottom (at height y from the centre the visible width is `2 * sqrt(240² - y²)`). Prefer layouts
  that follow the circle (centred stacks, curved or tapered lists, round progress rings) over an
  inner square.
- Viewed from ~1 m away on a desk: body text ≥ 20 sp, titles ≥ 28 sp. Touch targets ≥ 64 dp.
- Avoid number input (keyboard bug). Prefer lists, big buttons, steppers, paste.
- Dark backgrounds (the panel is small and bright). Low RAM: avoid large bitmaps; prefer vector
  drawables and simple Views.

## Immersive mode (system bars hidden)
While the app runs, the status bar and the navigation bar are hidden ("immersive sticky"); a swipe
from the top or bottom edge shows them for a moment, then they hide again. minSdk 29, the Spot is 30:
- **API 30+**: `window.setDecorFitsSystemWindows(false)`, then
  `window.insetsController?.hide(WindowInsets.Type.systemBars())` and
  `systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`.
- **API 29**: `window.decorView.systemUiVisibility = SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
  SYSTEM_UI_FLAG_FULLSCREEN or SYSTEM_UI_FLAG_HIDE_NAVIGATION or SYSTEM_UI_FLAG_LAYOUT_STABLE or
  SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION` (deprecated on 30, still works).
- Apply it in `onCreate` and again in `onWindowFocusChanged(true)` and `onResume` (dialogs and the
  transient bars can reset it). Set `layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`.
- Lay content out for the whole 480×480 frame; don't pad for the bars.
- **Only a real-device screenshot proves the bars are hidden**: Robolectric doesn't draw system bars,
  so `./dev/round-shots` can't show it. Say in your report that the owner must confirm it on the Spot
  (`./dev/screenshot`).

## Accessibility
- **Never state by colour alone**: online / offline / busy also get a shape, icon or word.
- **Contrast WCAG AA**: body text 4.5:1, large text (≥ 24 sp, or ≥ 18.7 sp bold) and icons 3:1, against
  the real background.
- Icons and image buttons have a `contentDescription`.
- **System font scaling** must not push text out of the circle: text near the edge wraps, shortens
  with an ellipsis or the layout grows inward; nothing is cut by the circle's edge. Check a 1.3× state
  (`RoundScreenshotTest.mainLargeFont`).

## Motion and power
- Continuous animation is limited to bot characters while working or needing input, as requested by
  the owner to match the upstream iOS/macOS clients. Idle, failed and unknown faces stay still.
- At most 20 fps (50 ms between frames), with an injectable Clock for deterministic poses. Schedule
  only when explicitly enabled, attached, visible in the viewport, in the foreground and the system
  animator duration scale is nonzero. Cancel pending callbacks immediately when a gate closes;
  resume with one loop only. Reuse paints, paths, grid data and callbacks; no per-frame allocations.
- The unpaired full-screen character may gently look around and blink while waiting (#61), with
  idle meaning, fixed position and the same visibility, foreground and animation-scale gates.
- All other continuous animations (spinners, pulsing, marquees) remain prohibited. State changes may
  use a short fade (≤ 200 ms). Avoid static bright areas (burn-in).

## Round screenshots (any worktree, no device)
`./dev/round-shots` runs `RoundScreenshotTest` on the JVM (Robolectric, real Android graphics:
API 30, `w480dp-h480dp-round-mdpi`, `isScreenRound` true) and writes `screenshots/round/<name>.png`:
480×480, everything outside the radius-240 circle painted black, no inset. `./dev/check` runs it too.
Render a view with `RoundShot.capture(view, "<name>")`, fed with fake data.

### Checklist: one screenshot per state
For every screen, a test and a PNG for each of these states (as soon as the screen shows bots):
1. no bots;
2. one bot;
3. many bots (more than fit);
4. offline (host unreachable) and a bot in an error or offline state;
5. very long bot and host names;
6. font scale 1.3.

For each PNG check: is anything important touching or cut by the circle's edge? Is space near the
edge wasted? Do long names wrap or end in an ellipsis instead of overflowing? Is the contrast enough
on the dark background? Is every state readable without colour?

## Check every UI change
1. `./dev/round-shots`, then open each PNG and go through the checklist above.
2. The real Spot (owner only, from a machine on the tailnet): `./dev/install-spot`, then
   `./dev/screenshot ui.png`. Agents never touch the device: say what is left for the owner to confirm
   (immersive mode, touch, speed).
3. Mention in your report what you saw.
