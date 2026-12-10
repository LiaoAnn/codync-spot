# Startup tail diagnostics (#93)

Diagnostics only: no production optimization, handshake bypass, protocol or UI change.
Baseline app c19e3ca / spot-v1117. Owner host versions remain unknown; v2.58.3 describes
the disposable testhosts only.

`SpotAttempt` is release-available alongside `SpotStartup`, limited to three attempts per
computer **per process**, at most thirteen lines each. hN persists through connection recreation;
aN increments on reconnect. Later attempts use the no-op observer. A new process provides a fresh
budget. Agents never operate the Spot. Logging is bounded by phases, not frames; tests can use
`ConnectionEvents.NONE`. No payload, ID, name, address, token, code or key enters the trace sink.
Memory is a finite phase set and scalar counters per active attempt, plus per-computer observers.

Format: `hN aN phase=ENUM elapsed=milliseconds events=count bytes=count`. Every attempt uses one
monotonic nanoTime clock and origin. Compare differences within one process/PID and hN/aN; a fresh
process reuses anonymous labels, so retain logcat's process metadata. Missing phases indicate
an incomplete attempt, not zero duration. Legacy summary first-values may cross retries; failed=0
does not establish no retry. Cold means first Activity in process, not empty cache or absent AOT.

| Phase | Boundary |
| --- | --- |
| START | Before address race |
| SECURED | First verified handshake in race, possibly another candidate than winner |
| RACE_WINNER | Race consumes successful result |
| RACE_FINALIZED | Race joined/cancelled all candidates, before session creation |
| HELLO_QUEUED | RPC waiter registered, before writer/codec/send |
| HELLO_WRITTEN | All frames handed to socket send; OkHttp enqueue, not network flush |
| HELLO_FIRST_WIRE | First socket receive while hello pending; uncorrelated, before parse/decrypt |
| HELLO_DECRYPTED | Parsed whole matching RPC ok/err, before waiter delivery |
| HELLO_COMPLETED | Caller resumed and computerId verified |
| SUBSCRIBE_SENT | First events subscription handed to socket send |
| FIRST_EVENT | First event consumed for reducer |
| READY | Reducer first ready, before state/UI publication |

Counts include applied events hello and final ready-causing event. Bytes include their plaintext
RPC envelopes, not wire/base64 bytes; no JSON reserialization. Prefetched live and cancelled-stream
events are excluded. Resync before readiness includes applied resync and replacement stream: these
are cumulative catch-up work counts through first readiness, not one snapshot's exact size. After
READY counting stops. This does not separately profile crypto, JSON, queue pressure or reducer CPU.
Likewise hello queued→decrypted combines local work, transport and host waiting; it is not server time.

## Isolated experiment

Run through connector sandbox (no installations or real hosts):

```sh
./dev/test --tests dev.codyncspot.connection.StartupTailExperimentTest
CODYNC_SPOT_E2E=1 ./dev/test --tests dev.codyncspot.connection.TestHostE2ETest
./dev/check
```

Fixed one bot each on two FakeHosts; h1 hello delay=0, h2=0/200ms; history=0/200/2000
synthetic entry envelopes with 1024 padding characters. Events hello + one bot event complete
catch-up, followed by 100 live bot events testing the counting boundary. Real frame codec, JSON,
subscription channel and reducer run; no injected history-processing sleeps. Separate held-hello test
blocks h2 until h1 ready. Output includes counts, ready elapsed, hello queued→matching reply and
first applied event→ready deltas. JVM wall-clock results include scheduling/warmup; single rows are
diagnostic controls, not benchmarks proving Spot performance.
The synthetic host drivers share the runBlocking event loop: sealing h1's history can postpone h2's
hello handling. The held-hello test separately establishes client independence; matrix hello times
must not be read as a measurement of official host hello CPU or transport.

Example control run (dev VM JVM, one sample per row, not Spot milliseconds):

| Synthetic history | h2 injected delay | h2 hello interval | h2 catch-up interval | Applied events | Plaintext bytes |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 0 | 0 | 14 | 0 | 2 | 132 |
| 0 | 200 | 202 | 0 | 2 | 132 |
| 200 | 0 | 60 | 89 | 202 | 216934 |
| 200 | 200 | 203 | 44 | 202 | 216934 |
| 2000 | 0 | 234 | 304 | 2002 | 2168135 |
| 2000 | 200 | 341 | 236 | 2002 | 2168135 |

Zero milliseconds means less than clock reporting resolution, not zero work. The 100 subsequent live
events are excluded in every row. Increased synthetic history exposes a distinct catch-up interval;
the controls establish observability, not the cause of the real h2 delay.

Official testhost admin exposes start/stop/restart/pair/approve/fake-bot and read helpers, without
exact historical-volume or hello-delay controls. No helper/official-host/infra/device modification.
Official E2E checks actual pairing, encrypted roster and two-host independence. Synthetic ignored
entries do not reproduce official entry/artifact/icon shapes, storage reads, devices/addresses probes,
network conditions or 32-bit Android CPU/scheduling. Fast JVM results cannot exclude those costs.
Owner/Bob must provide new anonymous same-attempt logs, app version and host versions to locate
the real 1117 tail. firstFrame is traversal approximation; botsShown does not prove selected-page visibility.
