---
name: round-screen-ui
description: Use when designing or changing any screen, layout, text size or touch target for the Echo Spot's 480x480 round display.
---

# UI for a 480×480 round screen

- mdpi: **1 dp = 1 px**. Screen is 480×480 dp.
- The visible area is a **circle**, diameter 480. A square safely inside it is about **340×340**
  (inset ~70 dp from each edge). Text and buttons go inside that; backgrounds may fill the whole square.
- Top and bottom edges are cut the most. Put titles a bit lower and actions a bit higher than on a phone.
- The system status bar (top) and nav bar (bottom) are visible unless you hide them. Use full screen
  (immersive) for the bot view.
- Viewed from ~1 m away on a desk: body text ≥ 20 sp, titles ≥ 28 sp. Touch targets ≥ 64 dp.
- Avoid number input (keyboard bug). Prefer lists, big buttons, steppers, paste.
- Dark backgrounds (the panel is small and bright). High contrast.
- Low RAM: avoid large bitmaps; prefer vector drawables and simple Views.

## Check every UI change
1. `./dev/install-spot`
2. `./dev/screenshot ui.png` and look at it. Picture the circle: is anything important near a corner?
3. Mention in your report what you saw.
