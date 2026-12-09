# Source of this vendored skill

- Upstream: https://github.com/rcosteira79/android-skills, path `plugins/android-skills/skills/android-debugging/`
- Pinned commit: `fa39ae26f224fac45b32280f66ac839ae57b4c64` (2026-11-10), copied unchanged (`SKILL.md`) with the
  repo's MIT `LICENSE`.
- Reviewed before copying: no scripts, no downloads.
- Notes for this repo (they override the skill where they differ):
  - Don't install what it suggests (the `android` CLI, `android skills add …`, other plugins). Ask the
    maintainer instead (AGENTS.md rule 9).
  - The real Spot is the owner's: adb, logcat and ANR pulls on it only through `./dev/adb` and the
    Spot lock, by the owner (skill `spot-device`). Agents debug on the JVM (`./dev/test`).
  - The Compose and R8 sections don't apply today (Views, debug builds only).
- To update: copy the folder again at a newer pinned commit, review the diff in a PR, update this file.
