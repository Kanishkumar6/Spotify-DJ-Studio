# API reference

Base URL: `http://localhost:8080/api`. JSON requests use `Content-Type: application/json`. All routes require `Authorization: Bearer <accessToken>` except registration, login, refresh, health, and public track reads. IDs shown below are examples.

## Authentication and catalog

| Method | Path | Access | Behavior |
|---|---|---|---|
| POST | `/auth/register` | Public | `{"username":"dj_user","password":"password123"}` creates a Listener. Username ≥3, password ≥8. |
| POST | `/auth/login` | Public | Same credentials; returns access/refresh tokens, role, and username. |
| POST | `/auth/refresh` | Public | `{"refreshToken":"…"}` rotates a one-time refresh token. |
| POST | `/auth/logout` | Public | Deletes the supplied refresh token. |
| GET | `/tracks` | Public | Returns catalog profiles. |
| GET | `/tracks/{id}` | Public | Reads one profile. |
| POST | `/tracks` | Admin | Adds acoustic profile; validates title/artist, BPM 1–300, Camelot key, and energy/valence 0–1. |

## Lounge, queue, chat, and AI DJ

| Method | Path | Access | Behavior |
|---|---|---|---|
| POST | `/lounges` | Signed-in | Creates lounge. Optional `name`, `vibe`, `maxParticipants` (2–50). Creator is Host. |
| GET | `/lounge/{code}` | Member | Returns lounge snapshot. |
| POST | `/lounge/{code}/join` | Signed-in | Joins by invite code; rejects locked/ended/full rooms. |
| POST | `/lounge/{code}/lock` | Host/Co-DJ | `{"locked":true}` locks or unlocks joining. |
| POST | `/lounge/{code}/roles` | Host | `{"username":"listener","role":"CO_DJ"}` assigns Listener/Co-DJ/Host and supports Host transfer. |
| POST | `/lounge/{code}/mute` | Host/Co-DJ | `{"username":"listener","muted":true}` mutes/unmutes chat. |
| POST | `/lounge/{code}/remove` | Host/Co-DJ | `{"username":"listener"}` removes a room participant. Transfer Host role first if removing the active Host. |
| POST | `/lounge/{code}/end` | Host/Co-DJ | Ends room. |
| POST | `/lounge/{code}/queue` | Member | `{"trackId":"…"}` adds a catalog track. |
| POST | `/lounge/{code}/vote/{itemId}` | Member | Adds one vote per user per queue item; updates stable vote ranking. |
| POST | `/lounge/{code}/next` | Host/Co-DJ | Promotes queue head to Now Playing. |
| POST | `/lounge/{code}/chat` | Member | `{"message":"great vibe"}` persists and broadcasts chat and sentiment. Message max 500 chars. |
| GET | `/lounge/{code}/chat` | Member | Reads recent history (up to 100). |
| POST | `/lounge/{code}/ai/ask` | Member | `{"question":"Who made this track?"}` returns a metadata-grounded answer with `sources`. |
| POST | `/lounge/{code}/segue` | Member | Selects a hard-rule-compatible candidate and returns acoustic explanation, transition text, and source fields. |

## Soundclash, profiles, and analytics

| Method | Path | Access | Behavior |
|---|---|---|---|
| POST | `/lounge/{code}/battle` | Member | `{"trackId":"…"}` submits candidate to active battle, or opens a 30-second battle. Up to four candidates. |
| GET | `/lounge/{code}/battle` | Member | Returns active battle. |
| POST | `/battle/{id}/vote` | Member | `{"entryId":"…"}` casts one vote. |
| POST | `/battle/{id}/resolve` | Host/Co-DJ | Resolves after voting closes and inserts winning track at queue head. Optional `{"force":true}` is a Host/Co-DJ override. |
| POST | `/interactions` | Signed-in | Records `trackId`, `playedSeconds`, `completed`, `liked`, optional `coListenedWith`. User identity comes from JWT. |
| GET | `/interactions/mine` | Signed-in | Reads current user's interaction history. |
| GET | `/recommendations` | Signed-in | Returns ranked track candidates with score/reason. |
| GET | `/dashboard/{username}` | Self/Admin | Returns lounge history, interaction counts, and acoustic taste profile. |
| GET | `/lounge/{code}/analytics` | Member | Returns event counts, duration, current/peak participant counts, Soundclashes, AI questions, and sentiment timeline. |
| GET | `/actuator/health` | Public | Spring health. |
| GET | `/api/health/queue` | Signed-in | Reactive queue gateway health. |

## WebSocket

Connect to `ws://localhost:8080/ws/lounge/{code}?token={urlEncodedAccessToken}`. The handshake validates the JWT and lounge membership; reconnect receives a new `lounge.snapshot` before live events. Events use `{ "type":"…", "data":…, "at":"ISO-8601" }`.

Event types: `lounge.snapshot`, `presence.snapshot`, `presence.joined`, `presence.left`, `participant.muted`, `participant.removed`, `lounge.settings`, `lounge.role.updated`, `lounge.ended`, `queue.updated`, `track.changed`, `chat.message`, `chat.typing`, `chat.reaction`, `sentiment.updated`, `ai.answer`, `ai.dj_announcement`, `battle.opened`, `battle.updated`, `battle.resolved`.

Presence is connection-level; if the Host goes offline, queue changes return HTTP 409 until the Host reconnects. Typing indicators and a small emoji reaction set are ephemeral. The WebSocket currently broadcasts state/events from one application process; it does not implement ping/pong latency probes, multi-instance fan-out, or durable presence leases.
