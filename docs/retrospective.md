# Retrospective and submission notes

## Delivered

The prototype has an end-to-end React, Spring WebFlux, MongoDB, and JWT stack. It includes account creation, lounge creation/join by invite, a persisted collaborative queue and chat, WebSocket updates, a deterministic acoustic segue matcher, rolling chat sentiment, metadata-grounded track Q&A, a timed multi-candidate Soundclash, listener interaction capture, ranked recommendations, analytics, and an admin-only acoustic profile API. The app uses authored fictional profiles and one attributed Creative Commons demo track.

## Deliberate limits

- The PRD's “AI” narrative uses deterministic retrieval/templates grounded in track metadata. No external LLM is configured, so it is private, predictable, and citation-oriented, but less expressive than generated natural language.
- Sentiment is a keyword baseline; no ≥85% accuracy claim until a manually labeled data set is scored.
- Recommendation ranking is a small hybrid prototype. Content-based ranking works from recorded acoustic likes; collaborative ranking only contributes when co-listening user IDs are present. No Precision@5 claim is made.
- Soundclash opens on the first candidate, accepts up to four candidates, allows a 30-second voting period, and requires a Host/Co-DJ to resolve after it closes. The AI does not auto-resolve ties.
- Presence notifications are live connection events, while room membership remains persisted until an explicit room action. Queue mutations pause while the Host is disconnected; typing, emoji reactions, mute/remove, and Host transfer are implemented. Connection-quality indicators, sync ping/pong, durable presence leases, and cross-process WebSocket fan-out are not implemented.
- The admin track-upload API is implemented; a dedicated admin page is not. Bootstrap admin setup requires environment variables before initial account creation.
- Only the CC BY 3.0 demo track is playable. Other authored tracks have acoustic metadata but no audio asset. This respects the brief's non-commercial audio boundary.
- Recorded two-session walkthrough and real queue drift/API/AI latency measurements remain submission evidence tasks. Do not report targets as measured results.

## Next improvements

Add multi-client integration/load tests, durable presence leases, host disconnect behavior and participant moderation, an admin track editor, consent-based co-listening capture, offline recommendation evaluation, and measured latency/drift reports. If an LLM is later configured, retain the current source-grounding and “no relevant facts” fallback.
