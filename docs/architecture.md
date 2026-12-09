# Architecture

## Components

- **React/Vite client** provides signup/login, the live DJ console, hash-routed catalog/lounge/analytics views, audio playback for a credited demo, and browser WebSocket subscription.
- **Spring Boot 3 / Java 21** exposes JSON APIs and a reactive WebSocket endpoint using Spring WebFlux. Spring Security validates signed HS256 JWTs; role claims map to Spring authorities. Room membership and room roles are checked at each mutation.
- **MongoDB 7** persists users, track profiles, lounge snapshots, chat, Soundclash contests, playback interactions, analytics events, and hashed refresh sessions via reactive Spring Data repositories.
- **Docker Compose** runs Mongo, backend, and static Nginx frontend locally.

## Request and event flow

1. A user registers, then logs in; BCrypt stores the password hash. Login creates a one-hour access token and a random seven-day refresh token whose SHA-256 hash is persisted. Refresh rotates the token; logout revokes its session.
2. A Host creates a lounge. The lounge embeds its current track, ordered queue, participants and room roles. Others join with the invite code and their own JWT.
3. Queue/chat/battle mutations validate membership and role, persist the new document/event, then publish a room event through an in-process Reactor multicast sink. Connected clients update from events; a reconnect first receives a fresh `lounge.snapshot`.
4. The audio element plays only a profile with a supplied audio URL. When a Host/Co-DJ advances the queue, the server emits `track.changed`; connected clients update their current-track state.

The sink and per-room locks are process-local. They provide local single-instance synchronization; they are not a distributed lock or broker and should not be presented as a multi-replica deployment design.

## Data and curation

Mongo collections and fields are described in [schema.md](schema.md). Queue items are embedded for one-read lounge state. Queue votes use an event-backed per-user/per-item duplicate check and stable position tie-break. Soundclash stores 2–4 entries, one vote per member, a 30-second close time and a resolved winner.

Acoustic matching first rejects any candidate outside ±8% BPM (including half/double time) or outside same/adjacent/wrapped/relative Camelot keys. Valid tracks are ranked by 50% harmonic closeness, 30% energy fit against room sentiment, and 20% recency penalty. The selected segue response includes matching facts and a deterministic transition script. Track Q&A retrieves up to three metadata fields matching question tokens and cites them; when no facts match, it says so.

Sentiment classifies chat against small positive/negative keyword sets and calculates a rolling 30-message mean. It is an explainable baseline, not an ML sentiment model and not an 85%-accuracy claim. On process restart, its in-memory window resets; the room document retains its last stored score.

Recommendations combine acoustic similarity to liked/listened profiles with co-listening signals where present. This is a simple hybrid scorer; the UI can record likes and completed plays. The existing client does not yet collect co-listening cohorts automatically.

## Security boundaries

Registration is public but creates Listener role only. Admin provisioning is optional and environment-driven. Track-profile writes require Admin. Room lock/transfer/end require Host or Co-DJ as documented; room-role transfer requires Host. Advancing playback and Soundclash resolution require Host/Co-DJ. WebSocket handshake requires a JWT query token and room membership. Never commit `.env` or expose the signing secret.

## Local catalog

Startup seeds three fictional authored profiles plus “Endless Space” by SolusLunes. That audio file is attributed as CC BY 3.0. Metadata-only tracks remain visible and are valid for acoustic matching, but cannot play until a lawful audio asset is supplied. There is no Spotify account/API/catalog integration.
