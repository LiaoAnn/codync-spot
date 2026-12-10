# Project motion guidance (local adaptation; upstream documents unchanged)

This file is original project guidance. AGENTS.md and user instructions take precedence over every
vendored skill, including initial-response, handoff, installation, and framework-specific requirements.

## Installed sources
- find-animation-opportunities and animate: emilkowalski/skills at
  1251a9da920a3bb161f5210fa812c0d5e3405712, MIT, Copyright 2026 Emil Kowalski.
- ui-animation: mblode/agent-skills at 6e591042c56b80dab013822d4d17f4cb0d143dcc,
  MIT, Copyright 2026 Matthew Blode.
- Each directory includes LICENSE. motion-sources.lock.json lists original paths, fixed refs and
  SHA256 for every upstream file. Upstream SKILL.md and included Markdown references are byte-preserved.
- Installation was equivalent file vendoring via the worktree connector, not execution of the official
  Python installer: the dev container has no Python. The installer and github_utils.py were inspected.
  The owner authorized this adjustment rather than installing tools or writing the repo from the frontend.
- Only Markdown documentation and licenses are installed. Measurement scripts, eval fixtures, runtime
  packages and optional sibling skills are not installed or executed. This is documentation, not a
  supply-chain audit of the entire repositories. Skills become discoverable on a subsequent agent turn.

## Reference boundaries
All animate/RECIPES.md and ui-animation/references/*.md files are included. Relative links within these
included documents retain their original targets. Cross-skill routes (for example ../choreograph,
../pick-ui-library and related ui-design/product-design skills) refer to optional upstream siblings,
not local installations. Resolve those paths against the corresponding fixed-ref GitHub tree above
for read-only context; do not install them automatically. ui-animation scripts/* commands refer to
omitted optional measurement tooling; they are unavailable here and must not be run. No recording
reverse engineering is needed for these Android fades. Do not claim all optional routes are installed.

## Applying principles to Android Views
1. Use find-animation-opportunities as a read-only filter: frequency, purpose, speed, function.
   This task authorizes only selector, host connection notice, and needsYou changes.
2. Use animate for interruption and paired open/close reasoning. Use existing Android ValueAnimator
   and DecelerateInterpolator vocabulary; CSS, WAAPI, Motion/React, SwiftUI and UIKit APIs are examples,
   not Android dependencies or performance guarantees.
3. Use ui-animation decision/review references for continuity, immediate feedback and review.
   Android lifecycle tests and actual rendered frames replace browser DevTools evidence.
4. Repo budgets win: fades <=200ms, no per-frame layout/allocation; avatars <=20fps and only while
   explicitly active, attached, viewport-visible, foreground, not covered by an overlay.
5. System animation scale 0 means immediate correct final state and no callbacks. This overrides
   upstream advice to retain reduced-motion fades. Hidden/detach/inactive cancels and settles.
6. State commits immediately. Retarget rapid toggles from the current visual value. Do not queue
   events, replay equal binds or treat a different BotKey as the same identity.
7. Preserve official ripple, badge dimensions (owner's half-width/half-height decision), dot semantics
   and error visibility. Animate local paint opacity rather than page stale alpha. Reserve the dot slot
   so the name does not shift. No new facial expressions, bounce, hover, audio, haptics or runtime.
8. Selector uses one surface fade for scrim and content; no row stagger or scaling of text.
   A pure fade intentionally overrides the web review's mandatory scale entrance: whole-circle clipping,
   stable touch targets and reading stability take priority.
9. Verify real pages/factories, full BotKey across hosts, foreground/overlay gates, reverse/cancel,
   scale0, burn-in/clip and internal 1.3 font compatibility. Show the owner only normal-font PNGs and
   actual rendered animation frames. Obtain explicit UI approval before merge.

## Four-gate choices
| Surface | Frequency (estimated, no telemetry) | Purpose | Speed | Function |
| --- | --- | --- | --- | --- |
| Selector | occasional | feedback/continuity | open 180ms, close 120ms | data first; stable rows |
| Host notice | state changes only | state indication | <=180ms | cached bots stay readable |
| needsYou | true same-key changes only | state indication | <=160ms | no label motion/rebind replay |

Rejected: persistent header breathing/reconnect spinner (power and distraction), row staggers
(data stability), new route animations (owned by #62), waiting pose (owned by #61), confetti,
hover/audio/haptics and group transitions (outside authorization or no functional benefit).
