# DJ Studio

DJ Studio is a locally runnable collaborative listening prototype built against the uploaded internship brief. The stack is React, Java 21, Spring Boot/WebFlux, reactive MongoDB, JWT security, and WebSockets. It is an independent educational project: it does not connect to Spotify or commercial music catalogs.

## Features

- User registration/login, one-hour access JWTs, seven-day rotating refresh tokens, logout, BCrypt password storage, and role checks for Listener, Co-DJ, Host, and Admin.
- Host lounge creation, invite-code joining, capacity/lock/status fields, participant mute/remove, room role assignment/Host transfer, and persisted lounge/chat/event state. Queue changes pause while the Host is disconnected.
- Shared queue additions and stable vote ordering; authenticated WebSocket snapshots and live queue, chat, sentiment, track, battle, and AI-DJ events.
- One demo audio file with browser play/pause, seek, volume, and queue advance. The other catalog profiles are metadata-only; the player reports when they have no audio asset.
- Camelot compatibility (same, adjacent including wheel wrap, and relative key) and BPM ±8%, including half/double-time checks. Segue choices use harmonic fit, energy fit against current sentiment, and a recency term; the result includes grounded metadata and transition text.
- Chat history with a rolling keyword sentiment baseline, a track-metadata Q&A endpoint, multi-candidate Soundclash (2–4 candidates, one vote per participant, timed voting, queue insertion), and interaction-based recommendations.
- Admin acoustic-profile upload endpoint, real lounge analytics, and a user taste dashboard.

## Run with Docker Desktop

Prerequisites: Docker Desktop with Linux containers enabled. Start Docker Desktop and wait until it says the engine is running.

1. Open PowerShell in the project folder.
2. Copy the sample environment file once: `Copy-Item .env.example .env`.
3. Open `.env` and replace `JWT_SECRET` with a unique random secret of at least 32 characters. Do not commit `.env`.
4. Build and start the stack: `docker compose up --build`.
5. Wait for the backend log `Started DjStudioApplication` and for the containers to show `Up`.
6. Open `http://localhost:5173` and register a user. The API health check is `http://localhost:8080/actuator/health`.
7. To use collaboration, sign in from a second browser/incognito window, open **Your lounges**, enter the first session’s invite code, and press **Join**.

Keep the terminal running while using the app. Stop it with `Ctrl+C`; restart later with `docker compose up`. To stop/remove containers while preserving Mongo data, use `docker compose down`. To reset all data, including accounts and lounges, use `docker compose down -v`.

Optional first admin: set both `BOOTSTRAP_ADMIN_USERNAME` and a password of at least 12 characters in `.env` before the first startup. Admin users can add tracks through `POST /api/tracks`. Do not use a normal listener account as an admin.

## Run locally without Docker

Start MongoDB at `localhost:27017`. In PowerShell:

```powershell
$env:JWT_SECRET = 'a-unique-local-secret-with-at-least-32-characters'
cd backend
mvn spring-boot:run
```

In a second terminal:

```powershell
cd frontend
npm install
npm run dev
```

Vite uses `http://localhost:5173` and the backend defaults to `http://localhost:8080/api`. Set `VITE_API_URL` if the API is elsewhere.

## First use

Register in the browser. The app creates a starter lounge and gives you an invite code in the header. The host can add tracks, chat, ask the AI DJ about the current track, request a segue, and open Soundclash by submitting queue tracks. Other signed-in users can join using the code, chat, add/vote on queue tracks, submit Soundclash candidates, and vote. The host advances playback using the next-track control and resolves a Soundclash after its 30-second voting window.

The queue and chat are shared server state. A listener cannot call host-only advance/resolve actions. User likes and completed plays are recorded for profile and recommendations. Recommendations begin with content-based acoustic similarity and incorporate co-listening signals if interaction data includes them.

## Project layout

```text
backend/     Spring Boot API, domain records, services, repositories, WebSocket, JUnit tests
frontend/    React/Vite client
docs/        Architecture, API reference, schema, test report, retrospective
docker-compose.yml
```

## Verification

```powershell
cd backend
mvn test
cd ../frontend
npm run build
```

See [API reference](docs/api-reference.md), [architecture](docs/architecture.md), [schema](docs/schema.md), [test report](docs/test-report.md), and [retrospective](docs/retrospective.md).

## Known limits

This remains a prototype and the remaining scope/evidence limits are listed in the retrospective. In particular, chat classification is a small keyword baseline, Q&A/banter use deterministic templates over track facts rather than a hosted LLM, presence is connection-level and in-memory, and no load-test/performance claim or demo recording is included. Only the credited demo track has audio; the rest are fictional authored acoustic profiles. Test results and runtime measurements must be reported as observed, never inferred from a successful build.
