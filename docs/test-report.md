# Test report

Last verification: 9 December 2026, local development build.

## Automated tests

`cd backend && mvn test`

- 12 JUnit tests passed; 0 failures, errors, or skipped.
- Acoustic matcher (6): BPM ±8%, half/double time, same/adjacent/relative keys, wheel wrap, malformed/clashing keys, selected-candidate validity, and 20 simulated segue selections.
- Queue ordering (2): vote-driven ranking, stable tie order, position normalization, unknown-item rejection.
- Room access policy (2): Listener denials and Host/Co-DJ/Admin authorization behavior.
- Sentiment engine (2): positive/negative/neutral classes, rolling score changes/window bound, room isolation.

`cd frontend && npm run build` succeeds with Vite. The build reports a non-fatal `lucide-react` module-level `use client` directive warning.

## Evidence limits

Docker runtime smoke check: backend, frontend, and MongoDB containers were up; health and catalog endpoints responded; two separately authenticated WebSocket clients connected to the same room; a guest joined, sent chat, and updated the sentiment; queue addition and voting succeeded; a two-candidate Soundclash accepted a vote and resolved into the queue; room locking succeeded; analytics reported both participants. Frontend was verified to build, but this was an API/WebSocket smoke check rather than a full browser walkthrough.

Unit tests and the smoke check do not establish the PRD's queue drift, P95 latency, or recommendation Precision@5 targets. Sentiment accuracy is also not claimed: the current keyword baseline has not been evaluated on a manually labeled corpus. Presence is in-memory and intended for a single backend instance. A browser recording of two clients and complete feature walkthrough still needs to be captured by the project author.
