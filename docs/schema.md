# MongoDB schema

Mongo uses Spring Data MongoDB documents. Queue rows are embedded in the lounge to read and update a room snapshot as one aggregate. All timestamps use UTC `Instant` values.

| Collection | Fields | Purpose |
|---|---|---|
| `users` | `_id`, `username`, `passwordHash`, `role`, `createdAt` | Account identity; password is BCrypt, role is Listener/Co-DJ/Host/Admin. |
| `tracks` | `_id`, `title`, `artist`, `album`, `artwork`, `audioUrl`, `bpm`, `key`, `energy`, `valence`, `tags`, `lore` | Catalog plus authored acoustic profile and grounded metadata. |
| `lounges` | `_id`, `name`, `inviteCode`, `hostId`, `vibe`, `nowPlayingId`, `queue[]`, `participants[]`, `participantRoles{}`, `mutedParticipants[]`, `sentiment`, `maxParticipants`, `locked`, `status`, `createdAt`, `endedAt` | Shared room state and embedded ordered queue. Queue row includes row ID, track snapshot, submitter, vote count, and position. |
| `chat_messages` | `_id`, `loungeId`, `userId`, `username`, `message`, `mood`, `createdAt` | Persisted room chat. |
| `battles` | `_id`, `loungeId`, `status`, `entries[]`, `votes{user:entry}`, `winnerId`, `createdAt`, `closesAt`, `resolvedAt` | Multi-candidate Soundclash and one vote per user. |
| `interactions` | `_id`, `userId`, `trackId`, `playedSeconds`, `completed`, `liked`, `coListenedWith[]`, `createdAt` | Personal and collaborative recommendation signals. |
| `lounge_events` | `_id`, `loungeId`, `userId`, `type`, `payload{}`, `createdAt` | Audit/analytics events. |
| `refresh_sessions` | `_id`, `userId`, `tokenHash`, `expiresAt`, `createdAt` | Revocable refresh-token hashes; raw refresh token is only returned once to the client. |

## Relationships

```text
users 1 ─── * interactions * ─── 1 tracks
users 1 ─── * chat_messages * ── 1 lounges
lounges 1 ─── * battles
lounges 1 ─── * lounge_events
lounges.queue[] ─── tracks (embedded track snapshot + track ID)
users 1 ─── * refresh_sessions
```

The prototype uses repository queries and application-side filtering for some lounge/history datasets. A production iteration should add unique indexes on normalized username/invite code, indexes on `(userId, createdAt)` for interactions, `(loungeId, createdAt)` for events/chat, and an expiry TTL index for refresh sessions; schema migrations/backfills should be explicit before adding those indexes to non-empty user data.
