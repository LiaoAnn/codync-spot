# Upstream Codync: license and porting rules

codync-spot is a client for [Codync](https://github.com/leepokai/Codync) ("built on Codync", not an official app).
Upstream Codync is licensed under the Apache License 2.0. This folder holds its [`LICENSE`](LICENSE) and
[`NOTICE`](NOTICE), copied unchanged from tag `v2.58.3` (commit `f47e47bc4754d84b25a462d920010fa70e998370`).
The APK ships them too, as `assets/codync/` (`app/build.gradle.kts` adds `third_party/` as an assets folder).

## Rules for code taken from upstream (every issue)

- Porting or adapting upstream code (Kotlin, Swift, TypeScript) is allowed under Apache-2.0. Every file that does
  starts with a header like:

  ```kotlin
  // Ported from Codync v2.58.3 apps/ios/Kit/Sources/CodyncKit/Design/CharacterAvatar.swift
  // (https://github.com/leepokai/Codync), Copyright 2026 Po Kai Lee and the Codync contributors,
  // licensed under the Apache License, Version 2.0 (third_party/codync/LICENSE).
  // Ported to Kotlin and modified for codync-spot: <what changed>.
  ```

  (Apache-2.0 section 4(b): modified files carry a notice that they were changed.)
- Keep `LICENSE` and `NOTICE` here as they are; other issues only add file headers, they don't edit this folder.
- The license covers code only. Don't use the Codync name, logo, app icon or marketing art (upstream
  `TRADEMARK.md`). Don't copy third-party assets bundled upstream under other licenses (the Octicons pull request
  glyphs in its NOTICE; Apple SF Symbols, which can't be used off Apple platforms).
