---
name: codync-protocol
description: Use when implementing or debugging Codync pairing, X-Wing handshake, frame crypto, inner RPC, events, or anything that talks to a codync-host.
---

# Codync protocol work

## Sources (upstream tag v2.58.3, Apache-2.0)
- Spec: https://github.com/leepokai/Codync/blob/v2.58.3/docs/reference/remote-relay.md
  (pairing `codync://pair?v=4&...`, X-Wing handshake, frame encryption, inner RPC, `events`).
- Test vectors: `docs/reference/fixtures/remote-relay-vectors.json` — copy into
  `app/src/test/resources/` with a note of the upstream tag and sha256.
- Reference implementation: `apps/android/core` (crypto, pairing, RPC, transport).
  Read it; don't copy big chunks without keeping the Apache-2.0 notice.
- Host behaviour: `host/src/` in the same repo.

## Order of work
1. Pure-Kotlin code + unit tests against the vectors (`./dev/gradle :app:testDebugUnitTest`).
2. End to end against the throwaway host:
   ```sh
   ./dev/testhost up
   ./dev/testhost pair          # JSON with pairingUrl (codync://pair?v=4...) — do not commit it
   ./dev/testhost fake-bot      # a bot running upstream fake_agent.py
   ./dev/testhost approve 123456   # the 6 digits the client shows, within 90 s
   ./dev/testhost logs
   ```
   Inside the dev container the host's local API is `$CODYNC_TESTHOST_URL`
   (Bearer token: `./dev/testhost token`). The test host is NOT in an account and registers with
   the public relay `api.codync.dev`, like any host. `./dev/testhost down` wipes it (tmpfs).
3. Only then try on the Spot (`./dev/install-spot`), still against the test host.

The fake agent: one text chunk, one tool call needing permission (Allow/Always/Reject), then a final reply.

## Never
- Connect to the real hosts `brain` / `codync`. Only the owner pairs those.
- Log or commit pairing URLs, keys, tokens.
- Use Google Play services / Firebase (the Spot has none).
- Use a crypto library that needs 64-bit native code (the Spot is armeabi-v7a only).
