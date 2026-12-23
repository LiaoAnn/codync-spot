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

## What the bot list shows
`RosterImpl` is the only place that decides which rows of the host's `bot` events reach the screens and the saved
roster: bots (`kind: "agent"`, or no `kind`) and the user's groups (`kind: "group"`), not `hidden` or `deleted`.
- **A conversation between two bots** is a `kind: "group"` row with a `conversation` object (`{}` or
  `{peer: {id, name}}`), which no other row has. It is not `hidden`. It is left out (#98). Codync-host 2.61.0 and later
  send it (`docs/reference/compatibility.md`; first public tag v2.63.0), so the v2.58.3 test host never does: test it
  with raw events. Source, at tag v2.64.3: `docs/features/groups-and-replies.md` "Two bots' conversations",
  `host/src/store/model.rs` `BotConfig::conversation`. Never judge by the name ("A ⇄ B") or the number of members.
- **An unknown `kind`** is left out: the owner wants bots and groups only. Add a new kind to the list on purpose.
- **A card that waits on the user inside a conversation** marks only the conversation's row (`waiting`, `dot`), not the
  bot's own. `ConversationCards` shows it on the bot that raised it (#100). While the row counts waiting cards, the
  bot is the one a waiting card (`entry`) names (`connectionRequest.botId`, else `data.author`); if the row counts more
  cards than are known, the one whose `groupChats[]` (`{group, status}`) says `needsYou` for that conversation. Don't use
  `groupChats` alone: a login, password or connector request ends the bot's turn, so `groupChats` drops it while the
  card waits, and it comes with the bot's row, which may be older than the conversation's. A card in the user's own
  group shows on the group only. Limit: a fresh subscription carries the newest 200 entries per chat, so an older
  request of that kind isn't shown.

## Read-only
The app shows the bot list and bot status only. Implement just what that needs (pairing, handshake,
frames, `hello`, the `events` subscription and read calls). No write calls: no sending messages,
no permission answers, no terminal or screen, no bot, thread or settings changes, no host admin.

## Order of work
1. Pure-Kotlin code + unit tests against the vectors (`./dev/gradle :app:testDebugUnitTest`).
2. End to end against the throwaway host:
   ```sh
   ./dev/testhost status        # starts with the sandbox (own machine: ./dev/testhost up first)
   ./dev/testhost pair          # JSON with pairingUrl (codync://pair?v=4...) — do not commit it
   ./dev/testhost fake-bot      # a bot running upstream fake_agent.py
   ./dev/testhost approve 123456   # the 6 digits the client shows, within 90 s
   ./dev/testhost logs
   ./dev/testhost restart       # a new, empty host (stop / start also work)
   ```
   A second, independent test host for two-host tests (e.g. one host drops, the other stays):
   the same commands with `--host 2` (`./dev/testhost --host 2 pair`, `… --host 2 restart`), at
   `$CODYNC_TESTHOST2_URL`. Its own identity (computerId, keys), bots and pairings.
   Inside the dev container the test host is `$CODYNC_TESTHOST_URL` (Bearer token for its local
   API: `./dev/testhost token`). It is NOT in an account, and its Codync cloud relay is off, so the
   pairing link's `urls` point straight at it inside this sandbox. `./dev/testhost restart` (or a new
   container) gives a new, empty host. The fake bot is used only to have a bot whose status changes; don't drive it from the app.
   **The Bearer token works only from loopback** (codync-host `host/src/api/http.rs`, `authorized()`):
   from the dev container, `POST /api/hello` with the token is always 401, by design. Check that a test
   host answers with `GET /health` (open to the network) or `./dev/testhost status`; the app itself
   uses `/channel`, which needs no token (the handshake authenticates).
   `./dev/testhost restart` restarts only codync-host, not the admin helper (`testhost.py`): a change
   to `testhost.py` takes effect only after the sandbox is rebuilt (down, then up).
   The helper's access log (in `./dev/testhost logs`) names routes only: `/approve/<redacted>`, never the 6 digits.
3. The connection layer (`dev.codyncspot.connection`, #17) end to end against both test hosts:
   ```sh
   ./dev/shell 'CODYNC_SPOT_E2E=1 ./dev/test --tests dev.codyncspot.connection.TestHostE2ETest'
   # a Codync bot: worktree_exec ["sh","-c","CODYNC_SPOT_E2E=1 ./dev/test --tests dev.codyncspot.connection.TestHostE2ETest"]
   ```
   It restarts both test hosts, pairs with each (the check code is approved through the helper, in
   memory), follows their bots, stops one and checks the other keeps going. Without `CODYNC_SPOT_E2E=1`
   it is skipped (a skip is not a pass). Unit tests use the in-memory host in `connection/FakeHost.kt`.
4. The real Spot is the owner's (`./dev/install-spot`, from a machine on the tailnet); agents stop at
   step 2 and say what the owner should check.

The fake agent: one text chunk, one tool call needing permission (Allow/Always/Reject), then a final reply.

## Never
- Connect to the real hosts `brain` / `codync`. Only the owner pairs those.
- Log or commit pairing URLs, keys, tokens.
- Use Google Play services / Firebase (the Spot has none).
- Use a crypto library that needs 64-bit native code (the Spot is armeabi-v7a only).
