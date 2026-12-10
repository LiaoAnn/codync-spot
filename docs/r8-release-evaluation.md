# Release R8 evaluation — issue #88

Decision (2026-12-10): **do not enable R8 in production yet**. Size reduction is substantial, but this dev environment cannot run the resulting shrunk DEX. Owner approved delivering this evaluation without enabling R8. The production Gradle settings, SDK/ABI, protocol, security checks, signing/deployment workflow and device scripts remain unchanged.

## Plan and provenance

Issue: https://github.com/LiaoAnn/codync-spot/issues/88 (author LiaoAnn, no comments before work began; no duplicate open PR).
Plan: https://github.com/LiaoAnn/codync-spot/issues/88#issuecomment-7581332188
Implementation plan: https://github.com/LiaoAnn/codync-spot/issues/88#issuecomment-7581332711

Both measurements use main `9324270f23199a07e5f9b3e2ff10b561960fe4f1`, unchanged source/dependency catalog, Gradle 9.6.0, AGP 9.4.1, JDK 21 and build-tools 37.0.0. minSdk 29, targetSdk 30, armeabi-v7a, unsigned local release versionCode 1. No AOT operation or resource shrinking. APKs are local unsigned release artifacts, not the signed CI release. Source synchronization confirmed no compose difference; no sandbox rebuild was needed.

Build jobs on the original connector worktree `codync-spot/r8-release-88`:

1. `./dev/gradle :app:assembleRelease --offline` — r8-baseline, exit 0, 1m37s (job wall time).
2. After preserving baseline, temporarily add to `android.buildTypes`:
   ```kotlin
   getByName("release") {
       isMinifyEnabled = true
       proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
   }
   ```
   Run the same command — r8-experiment, exit 0, 1m34s. Build log includes `:app:minifyReleaseWithR8`.
3. Preserve APK and the entire release mapping directory, then remove the temporary block. `git diff -- app/build.gradle.kts` is empty. No keep rules or experimental switch are shipped in this PR.

Jobs used the shared heavy lock without changing queued source or other jobs/caches. Build durations are neither runtime performance measurements nor a controlled build-speed comparison. No behavior change is shipped, so behavioral TDD RED/GREEN is not applicable; the two builds are a size baseline/experiment, not test passes demonstrating security.

## Artifact comparison

| Metric | Baseline release | Experimental R8 release | Reduction |
|---|---:|---:|---:|
| APK bytes (whole ZIP) | 10,848,114 | 809,345 | 92.54% |
| DEX bytes (uncompressed) | 10,758,416 | 720,116 | 93.31% |
| DEX defined classes | 9,111 | 842 | 90.76% |

Each APK contains a single `classes.dex`. APK bytes were measured with `wc -c`; DEX entries were extracted using `unzip` and measured with `wc -c`. Defined classes come from the DEX header's little-endian `class_defs_size` at offset 96 (`od -An -tu4 -j96 -N4`, this x86_64 container). This is a definition count, not number of loaded classes, method count or runtime allocation measurement. Input JAR size is not used as APK savings.

SHA-256:

- baseline APK: `9c2d7caef3af11028d5a732b8264c7a9d67a3e454a10444157ad1ae485ef316f`
- experimental APK: `e7cad0d5ad700ae4e11b5b633e93fcb7888eb85930de87dfde21747beb0e44ba`
- experimental mapping.txt: `ada6abeffbc5eaa793335a0cbcc7fd490d0c06f39913072d1773868009ce2fad`
- configuration.txt: `fcddced5637ebad8d9687a6843dfe9c0080251d8f5f87b8467e4b9e3f97f15d8`
- seeds.txt: `c3601ad1d7c9df136ef293e80c7140544a40b064ca2e2d1272bb2c3471315d8c`
- usage.txt: `24580c677e748602c60d57882fe369a8ccc0581717adf579a5cf0a5afd58c007`

Retained locally under the worktree's ignored `build/r8-evaluation/`: `baseline/app-release-unsigned.apk`, `baseline/dex/`, `shrunk/app-release-unsigned.apk`, `shrunk/dex/`, and `shrunk/mapping/` (includes mapping.txt/prt, configuration.txt, seeds.txt, usage.txt and analyzer outputs). Do not remove this worktree until this evidence is handed over or intentionally discarded. Artifacts were not installed, signed, uploaded to a Release or sent as a zip.

## Reflection, Providers and serialization

- `protocol/Crypto.kt` directly invokes BC lightweight Ed25519 and ChaCha20Poly1305; `XWing.kt` directly invokes BC's pure-Java X-Wing/ML-KEM/X25519 path, retaining existing size/signature/authentication checks. No app BC Provider registration or app `Class.forName` was found. This does **not** establish that dependency internals are reflection-free.
- SHA-256, HmacSHA256, SecureRandom and AndroidKeyStore AES/GCM use platform APIs/Providers. Those are runtime dependencies outside the app DEX; keeping every BC class cannot prove their behavior. Validate them on API 30.
- Baseline APK contains `META-INF/services/java.security.Provider` listing BC and BC PQC providers. Experimental APK has no such entry. This is an observed R8 result, not proof the descriptor is unnecessary. Test the app's actual Provider/service-loading paths and audit dependency references before deciding whether any narrow keep rule is required. No blanket `-keep org.bouncycastle.**` or blanket warning suppression was added by this experiment.
- Protocol JSON uses kotlinx.serialization JsonElement/JsonObject tree parsing and explicit fields. HostJson/RosterCacheJson use platform org.json with explicit schema. App source has no `@Serializable` model or reflective model serializer lookup. RosterCacheJson persists enum `.name` and reads `valueOf`: old baseline cache → shrunk app, shrunk round-trip and fresh-process reload must all be tested; do not assume enum optimization preserves persistence semantics.
- Inspect effective `configuration.txt`, rather than only JAR consumer files: it includes serialization's R8/common rules (annotations, companion/INSTANCE/serializer members), coroutines core/android R8 rules (including FastServiceLoader optimization), and OkHttp rules (public suffix package name, optional platform provider warnings). BC JAR exposed no proguard consumer file in the inventory. Existing dependency `-dontwarn` rules do not prove absence of missing runtime classes.
- Android manifest component entry points and callbacks receive generated Android/AGP rules. Actual launch/pairing/foreground lifecycle still require a shrunk-artifact test. No minimal custom keep rule is justified as verified by this evaluation.

## Third-party notices

The following APK entries have identical content SHA-256 before/after R8:

| Entry | SHA-256 |
|---|---|
| assets/codync/LICENSE | cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30 |
| assets/codync/NOTICE | 8247d6337c49eb702e82e1051bea4eb98efff17965f057244b71cc9300b60c0d |
| META-INF/LICENSE.md (BC MIT notice) | 0e01f1549c9022f406392ac2947d32223b7c2e977d21ea2f8c182fdeb4dae5fd |
| okhttp3/internal/publicsuffix/NOTICE | 8a9c58fbded5ea3474315e4a9824ca8b1486098a1a03e897e0b19419d5e1876a |

The missing Provider descriptor must not be reported as the SHA-256 of empty content: unzip reports it absent. This is separate from the preserved licenses above. No packaging exclusion was introduced.

## Runtime gate and concrete follow-up proposal

Preflight in the existing container found build-tools, cmdline-tools, platform-tools and android-37.0 platform, but no emulator/system-images, ART/dalvikvm executable or `app/src/androidTest`. No tools, SDKs, packages or dependencies were installed. Existing ProtocolVectorsTest/TestHostE2ETest/AppTestHostE2ETest and round screenshots run unshrunk JVM/Robolectric classes. Running them, even with the release unit-test task, cannot prove execution of the shrunk APK. R8 DEX cannot be loaded by the JVM as ordinary class files. Compile success is not runtime evidence.

Before enabling production shrinking, a separately approved runner/harness must:

1. Execute the target APK's shrunk DEX on API 30 ART. Record source/APK SHA, mapping identity and test result provenance. An instrumentation APK may contain fixtures/assertions/adapters but must not duplicate production classes or switch to pre-shrink intermediate classes. New test roots/keep rules must be reviewed so tests do not accidentally retain code that a production build removes.
2. Exercise official upstream remote-relay crypto vectors plus existing negative cases (malformed sizes, bad signatures, authentication failures) against target implementations. Do not weaken X-Wing/Ed25519 or validation for size.
3. Pair with both disposable testhosts, complete handshake, events subscription, initial and updated rosters. Disconnect one while keeping its host identity/credentials, prove the other keeps updating, then reconnect/re-handshake/resubscribe and catch up the first roster without re-pairing. Test restart with changed identity and NeedsPairing separately; that is not successful reconnect evidence.
4. Verify protocol JSON, platform Provider/Keystore round-trips, cache migration from unshrunk app and shrunk process-restart persistence, service-loader/Provider behavior, manifest launch/pairing activities and foreground resume. A pure protocol harness alone does not cover Keystore/Android startup.
5. Keep source/dependency/SDK/ABI/host-data conditions fixed between baseline and trial. Archive exact APK and complete R8 outputs with source SHA, tool versions and checksums. The current release workflow archives only APK, not mapping: this is a diagnostic gap for future enablement, not changed here because signing/deployment workflow is excluded. Resolve ownership/retention before any obfuscated production release; do not leave mapping only in an ephemeral worktree or a 3-day APK artifact.
6. Validate retrace using the matching mapping and a known runtime stack. SDK includes `retrace`; this assessment verifies mapping generation/preservation only and has not proven real crash retracing. Keep mapping access controlled because it reveals original symbol names; no secrets should enter diagnostics.

Preferred next step is maintainer approval for an isolated API 30 ART runner plus release-target instrumentation harness. This requires a separately scoped tool/image decision; this task does not install it. Alternatively owner/Bob can coordinate real-release verification only after a reviewable test harness/unsigned artifact and installation/signing plan exist. Agent does not receive real pairing links or operate any real host/device. No owner install is requested for the unvalidated experiment now.

Only after these gates pass should a follow-up PR enable R8 with the smallest demonstrated keep rules and obtain independent core-release review. Then owner/Bob measure cold/warm, cached/uncached firstFrame, botsShown, firstRoster, allRosters plus successful system Displayed/am start -W and video under fixed list/network/AOT conditions. R8 size reduction proves neither lower class-load cost nor a 10x/0.5s startup target; AOT results must be separate.

## Review and repository checks

Independent read-only review supported deferring enablement and found the three gaps now included above: dependency Provider descriptor, enum cache compatibility, same-identity successful reconnect. Final document/check review and CI results are reported in the PR/issue. This documentation-only deliverable changes no UI pixels; round outputs are regression evidence, not shrunk runtime validation. Final source diff must contain only this report, with no temporary minify block, security changes, workflow changes or neighboring-issue hunks.
