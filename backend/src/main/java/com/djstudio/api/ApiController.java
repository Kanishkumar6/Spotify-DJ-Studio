package com.djstudio.api;

import com.djstudio.domain.Models.*;
import com.djstudio.repo.*;
import com.djstudio.service.DjServices.*;
import com.djstudio.service.RoomAccessPolicy;
import com.djstudio.service.QueueState;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.*;
import reactor.core.scheduler.Schedulers;

@RestController
@RequestMapping("/api")
public class ApiController {
    private static final int ROOM_CAPACITY = 50;
    private static final int MAX_MESSAGE_LENGTH = 500;
    private final UserRepository users;
    private final TrackRepository tracks;
    private final LoungeRepository lounges;
    private final ChatRepository chat;
    private final BattleRepository battles;
    private final InteractionRepository interactions;
    private final LoungeEventRepository eventLog;
    private final RefreshSessionRepository refreshSessions;
    private final JwtEncoder jwtEncoder;
    private final SentimentEngine sentiment;
    private final LiveRooms liveRooms;
    private final AcousticMatcher acousticMatcher;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final Map<String, Semaphore> roomLocks = new ConcurrentHashMap<>();
    private static final Pattern CAM_KEY = Pattern.compile("(?:[1-9]|1[0-2])[AB]");

    public ApiController(UserRepository users, TrackRepository tracks, LoungeRepository lounges,
            ChatRepository chat, BattleRepository battles, InteractionRepository interactions,
            LoungeEventRepository eventLog, RefreshSessionRepository refreshSessions, JwtEncoder jwtEncoder, SentimentEngine sentiment,
            LiveRooms liveRooms, AcousticMatcher acousticMatcher) {
        this.users = users; this.tracks = tracks; this.lounges = lounges; this.chat = chat;
        this.battles = battles; this.interactions = interactions; this.eventLog = eventLog; this.refreshSessions=refreshSessions;
        this.jwtEncoder = jwtEncoder; this.sentiment = sentiment; this.liveRooms = liveRooms;
        this.acousticMatcher = acousticMatcher;
    }

    public record Credentials(String username, String password) {}
    public record Token(String accessToken, String refreshToken, String tokenType, long expiresIn, String role, String username) {}
    public record RefreshRequest(String refreshToken) {}
    public record ApiError(String message) {}

    @PostMapping("/auth/register")
    public Mono<User> register(@RequestBody Credentials credentials) {
        if (credentials.username() == null || credentials.username().trim().length() < 3
                || credentials.password() == null || credentials.password().length() < 8) {
            return Mono.error(badRequest("Username must be at least 3 characters and password at least 8."));
        }
        String username = credentials.username().trim();
        return users.findByUsername(username)
                .flatMap(existing -> Mono.<User>error(new ResponseStatusException(HttpStatus.CONFLICT, "Username is already taken.")))
                .switchIfEmpty(users.save(new User(null, username, passwords.encode(credentials.password()), Role.LISTENER, Instant.now())))
                .map(user -> new User(user.id(), user.username(), null, user.role(), user.createdAt()));
    }

    @PostMapping("/auth/login")
    public Mono<Token> login(@RequestBody Credentials credentials) {
        return users.findByUsername(credentials.username())
                .filter(user -> passwords.matches(credentials.password(), user.passwordHash()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.")))
                .flatMap(this::issueToken);
    }

    @PostMapping("/auth/refresh")
    public Mono<Token> refresh(@RequestBody RefreshRequest request) {
        if(request.refreshToken()==null||request.refreshToken().isBlank())return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Refresh token is required."));
        return refreshSessions.findByTokenHash(sha256(request.refreshToken())).filter(session->session.expiresAt().isAfter(Instant.now()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Refresh token is invalid or expired.")))
                .flatMap(session->users.findById(session.userId()).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED,"User session no longer exists.")))
                        .flatMap(user->refreshSessions.delete(session).then(issueToken(user))));
    }

    @PostMapping("/auth/logout")
    public Mono<Void> logout(@RequestBody RefreshRequest request) {
        if(request.refreshToken()==null||request.refreshToken().isBlank())return Mono.empty();
        return refreshSessions.findByTokenHash(sha256(request.refreshToken())).flatMap(refreshSessions::delete).then();
    }

    private Mono<Token> issueToken(User user){
        return Mono.defer(()->{
                    Instant now = Instant.now();
                    var claims = JwtClaimsSet.builder().subject(user.id()).issuedAt(now).expiresAt(now.plusSeconds(3600))
                            .claim("username", user.username()).claim("role", user.role().name()).build();
                    var header = JwsHeader.with(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build();
                    String jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
                    String refresh=UUID.randomUUID()+"."+UUID.randomUUID();
                    return refreshSessions.save(new RefreshSession(null,user.id(),sha256(refresh),now.plus(Duration.ofDays(7)),now))
                            .map(saved->new Token(jwt,refresh,"Bearer",3600,user.role().name(),user.username()));
                });
    }

    private String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 is unavailable",e);}}

    @GetMapping("/tracks")
    public Flux<Track> tracks() { return tracks.findAll().sort(Comparator.comparing(Track::title)); }

    @GetMapping("/tracks/{id}")
    public Mono<Track> getTrack(@PathVariable String id) {
        return tracks.findById(id).switchIfEmpty(Mono.error(notFound("Track not found.")));
    }

    @PostMapping("/tracks")
    @PreAuthorize("hasRole('ADMIN')")
    public Mono<Track> addTrack(@RequestBody Track track) {
        if (track.title() == null || track.title().isBlank() || track.artist() == null || track.artist().isBlank()
                || track.bpm() <= 0 || track.bpm() > 300 || !CAM_KEY.matcher(Objects.toString(track.key(), "")).matches()
                || track.energy() < 0 || track.energy() > 1 || track.valence() < 0 || track.valence() > 1) {
            return Mono.error(badRequest("Title, artist, positive BPM, a valid Camelot key, and energy/valence from 0 to 1 are required."));
        }
        return tracks.save(track);
    }

    @PostMapping("/lounges")
    public Mono<Lounge> createLounge(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String host = username(jwt);
        String name = body.getOrDefault("name", "Friday Night Sessions").trim();
        if (name.isBlank() || name.length() > 80) return Mono.error(badRequest("Lounge name must be 1–80 characters."));
        return tracks.findAll().collectList().flatMap(catalog -> {
            if (catalog.isEmpty()) return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Track catalog is empty."));
            Track nowPlaying = catalog.stream().filter(t -> t.audioUrl() != null && !t.audioUrl().isBlank()).findFirst().orElse(catalog.get(0));
            List<QueueItem> queue = catalog.stream().filter(t -> !t.id().equals(nowPlaying.id()))
                    .map(t -> new QueueItem(UUID.randomUUID().toString(), t, host, 0, 0)).toList();
            Map<String,Role> roles = new HashMap<>(); roles.put(host, Role.HOST);
            int capacity; try { capacity = Integer.parseInt(body.getOrDefault("maxParticipants", "50")); } catch (NumberFormatException e) { return Mono.error(badRequest("maxParticipants must be a number.")); }
            if (capacity < 2 || capacity > ROOM_CAPACITY) return Mono.error(badRequest("maxParticipants must be from 2 to 50."));
            Lounge lounge = new Lounge(null, name, inviteCode(), host, body.getOrDefault("vibe", "Feel good"),
                    nowPlaying.id(), queue, new HashSet<>(Set.of(host)), roles, new HashSet<>(), 0, capacity, false, "LIVE", Instant.now(), null);
            return lounges.save(lounge).flatMap(saved -> log(saved.inviteCode(), host, "lounge.created", Map.of("name", name, "participantCount", 1)).thenReturn(saved));
        });
    }

    @GetMapping("/lounge/{code}")
    public Mono<Lounge> getLounge(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) { return findLounge(code).flatMap(lounge->ensureMember(lounge,jwt).thenReturn(lounge)); }

    @PostMapping("/lounge/{code}/join")
    public Mono<Lounge> joinLounge(@PathVariable String code, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String username = username(jwt);
        if (username.isBlank()) return Mono.error(badRequest("Username is required."));
        return locked(code, () -> findLounge(code).flatMap(lounge -> {
            Set<String> members = new HashSet<>(safeSet(lounge.participants()));
            if (Boolean.TRUE.equals(lounge.locked()) || "ENDED".equals(lounge.status())) return Mono.error(new ResponseStatusException(HttpStatus.LOCKED, "This lounge is locked or has ended."));
            if (!members.contains(username) && members.size() >= capacity(lounge)) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Lounge is at capacity."));
            boolean joined = members.add(username);
            Map<String,Role> roles = new HashMap<>(safeRoles(lounge)); roles.putIfAbsent(username, Role.LISTENER);
            Lounge updated = copy(lounge, lounge.nowPlayingId(), lounge.queue(), members, roles, lounge.sentiment(), Boolean.TRUE.equals(lounge.locked()), lounge.status(), lounge.endedAt());
            return lounges.save(updated).flatMap(saved -> joined ? log(code, username, "presence.joined", Map.of("participantCount", members.size())).thenReturn(saved) : Mono.just(saved));
        }));
    }

    @PostMapping("/lounge/{code}/lock")
    public Mono<Lounge> lockLounge(@PathVariable String code, @RequestBody Map<String,Boolean> body, @AuthenticationPrincipal Jwt jwt) {
        return locked(code, () -> findLounge(code).flatMap(lounge -> {
            requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);
            boolean locked = Boolean.TRUE.equals(body.get("locked"));
            return lounges.save(copy(lounge,lounge.nowPlayingId(),lounge.queue(),safeSet(lounge.participants()),safeRoles(lounge),lounge.sentiment(),locked,lounge.status(),lounge.endedAt()))
                    .doOnSuccess(saved -> liveRooms.publish(code,"lounge.settings",Map.of("locked",locked)));
        }));
    }

    @PostMapping("/lounge/{code}/roles")
    public Mono<Lounge> assignRoomRole(@PathVariable String code, @RequestBody Map<String,String> body, @AuthenticationPrincipal Jwt jwt) {
        String member=clean(body.get("username"),40); Role role;
        try { role=Role.valueOf(body.getOrDefault("role","LISTENER").toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException e){return Mono.error(badRequest("Role must be LISTENER, CO_DJ or HOST."));}
        if(member.isBlank()||role==Role.ADMIN)return Mono.error(badRequest("Choose a room participant and a room role."));
        return locked(code,()->findLounge(code).flatMap(lounge->{
            requireRoomRole(lounge,jwt,Role.HOST);
            if(!safeSet(lounge.participants()).contains(member))return Mono.error(notFound("Participant is not in this lounge."));
            Map<String,Role> roles=new HashMap<>(safeRoles(lounge));roles.put(member,role);
            String hostId=role==Role.HOST?member:lounge.hostId();
            if(role==Role.HOST)roles.put(lounge.hostId(),Role.CO_DJ);
            return lounges.save(copy(lounge,lounge.nowPlayingId(),lounge.queue(),safeSet(lounge.participants()),roles,lounge.sentiment(),Boolean.TRUE.equals(lounge.locked()),lounge.status(),lounge.endedAt(),hostId))
                    .doOnSuccess(saved->liveRooms.publish(code,"lounge.role.updated",Map.of("username",member,"role",role.name())));
        }));
    }

    @PostMapping("/lounge/{code}/mute")
    public Mono<Lounge> muteParticipant(@PathVariable String code,@RequestBody Map<String,Object> body,@AuthenticationPrincipal Jwt jwt) {
        String target=clean(Objects.toString(body.get("username"),""),40); boolean muted=Boolean.parseBoolean(Objects.toString(body.get("muted"),"true"));
        return locked(code,()->findLounge(code).flatMap(lounge->{requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);
            if(target.isBlank()||!safeSet(lounge.participants()).contains(target))return Mono.error(notFound("Participant is not in this lounge."));
            if(target.equals(lounge.hostId()))return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,"The active Host cannot be muted."));
            Set<String> mutedUsers=new HashSet<>(lounge.mutedParticipants()==null?Set.of():lounge.mutedParticipants());
            if(muted)mutedUsers.add(target);else mutedUsers.remove(target);
            Lounge savedValue=new Lounge(lounge.id(),lounge.name(),lounge.inviteCode(),lounge.hostId(),lounge.vibe(),lounge.nowPlayingId(),lounge.queue(),safeSet(lounge.participants()),safeRoles(lounge),mutedUsers,lounge.sentiment(),capacity(lounge),Boolean.TRUE.equals(lounge.locked()),lounge.status(),lounge.createdAt(),lounge.endedAt());
            return lounges.save(savedValue).flatMap(saved->log(code,username(jwt),"participant.muted",Map.of("username",target,"muted",muted)).thenReturn(saved).doOnNext(value->liveRooms.publish(code,"participant.muted",Map.of("username",target,"muted",muted))));
        }));
    }

    @PostMapping("/lounge/{code}/remove")
    public Mono<Lounge> removeParticipant(@PathVariable String code,@RequestBody Map<String,String> body,@AuthenticationPrincipal Jwt jwt) {
        String target=clean(body.get("username"),40);
        return locked(code,()->findLounge(code).flatMap(lounge->{requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);
            if(target.isBlank()||target.equals(lounge.hostId()))return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,"Transfer Host role before removing the active Host."));
            Set<String> participants=safeSet(lounge.participants());if(!participants.remove(target))return Mono.error(notFound("Participant is not in this lounge."));
            Map<String,Role> roles=safeRoles(lounge);roles.remove(target);Set<String> mutedUsers=new HashSet<>(lounge.mutedParticipants()==null?Set.of():lounge.mutedParticipants());mutedUsers.remove(target);
            Lounge updated=new Lounge(lounge.id(),lounge.name(),lounge.inviteCode(),lounge.hostId(),lounge.vibe(),lounge.nowPlayingId(),lounge.queue(),participants,roles,mutedUsers,lounge.sentiment(),capacity(lounge),Boolean.TRUE.equals(lounge.locked()),lounge.status(),lounge.createdAt(),lounge.endedAt());
            return lounges.save(updated).flatMap(saved->log(code,username(jwt),"participant.removed",Map.of("username",target)).thenReturn(saved).doOnNext(value->liveRooms.publish(code,"participant.removed",Map.of("username",target,"participants",value.participants()))));
        }));
    }

    @PostMapping("/lounge/{code}/end")
    public Mono<Lounge> endLounge(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return locked(code,()->findLounge(code).flatMap(lounge->{requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);return lounges.save(copy(lounge,lounge.nowPlayingId(),lounge.queue(),safeSet(lounge.participants()),safeRoles(lounge),lounge.sentiment(),true,"ENDED",Instant.now()))
                .flatMap(saved->log(code,username(jwt),"lounge.ended",Map.of("endedAt",saved.endedAt())).thenReturn(saved))
                .doOnSuccess(saved->liveRooms.publish(code,"lounge.ended",Map.of("endedAt",saved.endedAt())));}));
    }

    @PostMapping("/lounge/{code}/queue")
    public Mono<Lounge> addQueueItem(@PathVariable String code, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String username = username(jwt);
        return locked(code, () -> findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(Mono.fromRunnable(()->ensureHostConnected(lounge))).then(tracks.findById(body.get("trackId")))
                .switchIfEmpty(Mono.error(notFound("Track not found."))).flatMap(track -> {
                    List<QueueItem> queue = new ArrayList<>(lounge.queue());
                    queue.add(new QueueItem(UUID.randomUUID().toString(), track, username, 0, queue.size()));
                    return saveQueue(lounge, queue, username, "queue.added", Map.of("trackId", track.id()));
                })));
    }

    @PostMapping("/lounge/{code}/vote/{itemId}")
    public Mono<Lounge> voteQueueItem(@PathVariable String code, @PathVariable String itemId, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String username = username(jwt);
        return locked(code, () -> findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(Mono.fromRunnable(()->ensureHostConnected(lounge)))
                .then(eventLog.findByLoungeIdOrderByCreatedAtAsc(lounge.inviteCode())
                        .filter(event -> event.type().equals("queue.vote") && username.equals(event.userId())
                                && itemId.equals(Objects.toString(event.payload().get("itemId"), ""))).hasElements())
                .flatMap(alreadyVoted -> alreadyVoted
                        ? Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "You have already voted for this queue item."))
                        : Mono.defer(() -> {
            List<QueueItem> queue;
            try { queue = QueueState.vote(lounge.queue(), itemId); }
            catch (IllegalArgumentException e) { return Mono.error(notFound(e.getMessage())); }
            return saveQueue(lounge, queue, username, "queue.vote", Map.of("itemId", itemId));
        }))));
    }

    @PostMapping("/lounge/{code}/next")
    public Mono<Lounge> nextTrack(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return locked(code, () -> findLounge(code).flatMap(lounge -> {
            requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);
            ensureHostConnected(lounge);
            if (lounge.queue().isEmpty()) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Queue is empty."));
            List<QueueItem> queue = new ArrayList<>(lounge.queue()); QueueItem next = queue.remove(0);
            return lounges.save(copy(lounge, next.track().id(), queue, safeSet(lounge.participants()), lounge.sentiment()))
                    .flatMap(saved -> log(code, "system", "track.changed", Map.of("trackId", next.track().id()))
                            .thenReturn(saved).doOnNext(result -> liveRooms.publish(code, "track.changed", result.nowPlayingId()))
                            .doOnNext(result -> liveRooms.publish(code, "queue.updated", result.queue())));
        }));
    }

    @PostMapping("/lounge/{code}/chat")
    public Mono<ChatMessage> sendChat(@PathVariable String code, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String message = clean(body.get("message"), MAX_MESSAGE_LENGTH);
        String username = username(jwt);
        if (message.isBlank()) return Mono.error(badRequest("Message must contain text."));
        return findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(Mono.defer(() -> {
            if(lounge.mutedParticipants()!=null&&lounge.mutedParticipants().contains(username))return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN,"You are muted in this lounge."));
            Mood mood = sentiment.classify(message); double score = sentiment.add(code, message);
            ChatMessage newMessage = new ChatMessage(null, code.toUpperCase(Locale.ROOT), username, username, message, mood, Instant.now());
            return chat.save(newMessage).flatMap(saved -> lounges.save(copy(lounge, lounge.nowPlayingId(), lounge.queue(), safeSet(lounge.participants()), score))
                    .then(log(code, username, "chat.message", Map.of("messageId", saved.id(), "mood", mood.name())))
                    .then(log(code, username, "sentiment.updated", Map.of("score", score, "mood", mood.name())))
                    .thenReturn(saved).doOnNext(m -> liveRooms.publish(code, "chat.message", m))
                    .doOnNext(m -> liveRooms.publish(code, "sentiment.updated", score)));
        })));
    }

    @GetMapping("/lounge/{code}/chat")
    public Flux<ChatMessage> chatHistory(@PathVariable String code,@AuthenticationPrincipal Jwt jwt) { return findLounge(code).flatMapMany(lounge->ensureMember(lounge,jwt).thenMany(chat.findAll().filter(m -> m.loungeId().equalsIgnoreCase(code)).sort(Comparator.comparing(ChatMessage::createdAt)).takeLast(100))); }

    @PostMapping("/lounge/{code}/ai/ask")
    public Mono<Map<String, Object>> askDj(@PathVariable String code, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String question = clean(body.get("question"), 500); String username = username(jwt);
        if (question.isBlank()) return Mono.error(badRequest("Question is required."));
        return findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(tracks.findById(lounge.nowPlayingId())).flatMap(track -> {
            Map<String, String> facts = new LinkedHashMap<>();
            facts.put("title", track.title()); facts.put("artist", track.artist()); facts.put("album", track.album());
            facts.put("bpm", Double.toString(track.bpm())); facts.put("camelotKey", track.key());
            facts.put("energy", Double.toString(track.energy())); facts.put("valence", Double.toString(track.valence()));
            if (track.lore() != null) facts.putAll(track.lore());
            Set<String> tokens = new HashSet<>(Arrays.asList(question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")));
            List<Map<String,String>> sources = facts.entrySet().stream()
                    .filter(entry -> tokens.stream().anyMatch(token -> token.length() > 2 && (entry.getKey().toLowerCase(Locale.ROOT).contains(token) || entry.getValue().toLowerCase(Locale.ROOT).contains(token))))
                    .limit(3).map(entry -> Map.of("field", entry.getKey(), "value", entry.getValue())).toList();
            String answer = sources.isEmpty() ? "I don't have a verified catalog note that answers that. I can only use the track profile and its authored lore." :
                    "From the track profile: " + String.join("; ", sources.stream().map(s -> s.get("field") + " — " + s.get("value")).toList()) + ".";
            Map<String,Object> response = Map.of("answer", answer, "sources", sources, "trackId", track.id(), "grounded", !sources.isEmpty());
            return log(code, username, "ai.question", Map.of("trackId", track.id(), "grounded", !sources.isEmpty()))
                    .thenReturn(response).doOnNext(value -> liveRooms.publish(code, "ai.answer", value));
        }));
    }

    @PostMapping("/lounge/{code}/segue")
    public Mono<Map<String, Object>> segue(@PathVariable String code,@AuthenticationPrincipal Jwt jwt) {
        return findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(tracks.findById(lounge.nowPlayingId())).flatMap(current ->
                Mono.zip(tracks.findAll().collectList(),eventLog.findByLoungeIdOrderByCreatedAtAsc(lounge.inviteCode()).collectList()).flatMap(tuple -> {
                    List<Track> candidates=tuple.getT1().stream().filter(track->!track.id().equals(current.id())).toList();
                    List<LoungeEvent> recentEvents=tuple.getT2().stream().filter(e->e.type().equals("track.changed")).toList();
                    Set<String> recent=new LinkedHashSet<>();
                    recentEvents.stream().skip(Math.max(0,recentEvents.size()-10)).forEach(event->{Object id=event.payload().get("trackId");if(id!=null)recent.add(id.toString());});
                    Track next=acousticMatcher.bestSegue(current,candidates,lounge.sentiment(),recent).orElse(null);
                    if(next==null)return Mono.just(Map.<String,Object>of("available",false,"reason","No candidate satisfies BPM ±8% and compatible Camelot key."));
                    double delta=Math.abs(next.bpm()-current.bpm())/current.bpm()*100;
                    Map<String,Object> result=Map.of("available",true,"track",next,"reason",String.format(Locale.ROOT,"%s → %s harmonic match; %.1f%% tempo difference.",current.key(),next.key(),delta),"banter",String.format("Moving from %s by %s into %s. The %s to %s key move and %.1f%% tempo gap keep the segue in range.",current.title(),current.artist(),next.title(),current.key(),next.key(),delta),"sources",List.of("current.key","candidate.key","current.bpm","candidate.bpm","candidate.artist"));
                    return log(code,username(jwt),"ai.segue",Map.of("currentTrackId",current.id(),"selectedTrackId",next.id(),"sources",result.get("sources")))
                            .thenReturn(result).doOnNext(value->liveRooms.publish(code,"ai.dj_announcement",value));
                })));
    }

    @PostMapping("/lounge/{code}/battle")
    public Mono<Battle> submitBattleCandidate(@PathVariable String code, @RequestBody Map<String, String> body,@AuthenticationPrincipal Jwt jwt) {
        String username = username(jwt);
        return locked(code, () -> findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).then(Mono.fromRunnable(()->ensureHostConnected(lounge))).then(tracks.findById(body.get("trackId"))).switchIfEmpty(Mono.error(notFound("Track not found."))).flatMap(track -> {
            return battles.findFirstByLoungeIdAndStatus(code.toUpperCase(Locale.ROOT), "OPEN").flatMap(existing -> {
                if (existing.entries().stream().anyMatch(entry -> entry.track().id().equals(track.id()))) return Mono.error(badRequest("That track is already in this Soundclash."));
                if (existing.entries().size() >= 4) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "A Soundclash can have at most four candidates."));
                List<QueueItem> entries = new ArrayList<>(existing.entries()); entries.add(new QueueItem(UUID.randomUUID().toString(), track, username, 0, entries.size()));
                Battle updated = new Battle(existing.id(), existing.loungeId(), existing.status(), entries, existing.votes(), existing.winnerId(), existing.createdAt(), existing.closesAt(), existing.resolvedAt());
                return battles.save(updated).flatMap(saved -> log(code, username, "battle.candidate", Map.of("battleId", saved.id(), "trackId", track.id())).thenReturn(saved).doOnNext(value -> liveRooms.publish(code, "battle.updated", value)));
            }).switchIfEmpty(Mono.defer(() -> {
                Instant now = Instant.now(); QueueItem entry = new QueueItem(UUID.randomUUID().toString(), track, username, 0, 0);
                Battle battle = new Battle(null, code.toUpperCase(Locale.ROOT), "OPEN", new ArrayList<>(List.of(entry)), new HashMap<>(), null, now, now.plusSeconds(30), null);
                return battles.save(battle).flatMap(saved -> log(code, username, "battle.opened", Map.of("battleId", saved.id())).thenReturn(saved).doOnNext(value -> liveRooms.publish(code, "battle.opened", value)));
            }));
        })));
    }

    @GetMapping("/lounge/{code}/battle")
    public Mono<Battle> activeBattle(@PathVariable String code,@AuthenticationPrincipal Jwt jwt) {
        return findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt)
                .then(battles.findFirstByLoungeIdAndStatus(code.toUpperCase(Locale.ROOT), "OPEN")
                        .switchIfEmpty(Mono.error(notFound("No active Soundclash.")))));
    }

    @PostMapping("/battle/{id}/vote")
    public Mono<Battle> voteBattle(@PathVariable String id, @RequestBody Map<String, String> body,@AuthenticationPrincipal Jwt jwt) {
        String username = username(jwt); String entryId = body.get("entryId");
        return battles.findById(id).switchIfEmpty(Mono.error(notFound("Battle not found."))).flatMap(battle -> {
            return findLounge(battle.loungeId()).flatMap(lounge -> ensureMember(lounge,jwt).then(Mono.defer(() -> {
            if (!"OPEN".equals(battle.status()) || Instant.now().isAfter(battle.closesAt())) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Voting is closed."));
            if (battle.entries().stream().noneMatch(entry -> entry.id().equals(entryId))) return Mono.error(badRequest("Choose one of the submitted tracks."));
            if (battle.votes().containsKey(username)) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "You have already voted."));
            Map<String,String> votes = new HashMap<>(battle.votes()); votes.put(username, entryId);
            List<QueueItem> entries = battle.entries().stream().map(entry -> new QueueItem(entry.id(), entry.track(), entry.addedBy(), (int)votes.values().stream().filter(entry.id()::equals).count(), entry.position())).toList();
            Battle updated = new Battle(battle.id(), battle.loungeId(), battle.status(), entries, votes, null, battle.createdAt(), battle.closesAt(), null);
            return battles.save(updated).flatMap(saved -> log(battle.loungeId(), username, "battle.vote", Map.of("battleId", id, "entryId", entryId)).thenReturn(saved).doOnNext(value -> liveRooms.publish(battle.loungeId(), "battle.updated", value)));
            })));
        });
    }

    @PostMapping("/battle/{id}/resolve")
    public Mono<Battle> resolveBattle(@PathVariable String id, @RequestBody(required = false) Map<String, Boolean> body,@AuthenticationPrincipal Jwt jwt) {
        boolean force = body != null && Boolean.TRUE.equals(body.get("force"));
        return battles.findById(id).switchIfEmpty(Mono.error(notFound("Battle not found."))).flatMap(battle -> {
            if (!"OPEN".equals(battle.status())) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Battle is already resolved."));
            if (battle.entries().size() < 2) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Submit at least two tracks before resolving."));
            if (!force && Instant.now().isBefore(battle.closesAt())) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "The vote is still open."));
            String winnerId = battle.entries().stream().max(Comparator.comparingLong(entry -> battle.votes().values().stream().filter(entry.id()::equals).count())).orElseThrow().id();
            QueueItem winner = battle.entries().stream().filter(entry -> entry.id().equals(winnerId)).findFirst().orElseThrow();
            return locked(battle.loungeId(), () -> findLounge(battle.loungeId()).flatMap(lounge -> {
                requireRoomRole(lounge,jwt,Role.HOST,Role.CO_DJ);
                ensureHostConnected(lounge);
                List<QueueItem> queue = new ArrayList<>(lounge.queue());
                queue.removeIf(item -> item.track().id().equals(winner.track().id()));
                queue.add(0, new QueueItem(UUID.randomUUID().toString(), winner.track(), "soundclash", (int)battle.votes().values().stream().filter(winnerId::equals).count(), 0));
                return lounges.save(copy(lounge, lounge.nowPlayingId(), queue, safeSet(lounge.participants()), lounge.sentiment())).flatMap(savedLounge -> {
                    Instant now = Instant.now(); Battle resolved = new Battle(battle.id(), battle.loungeId(), "RESOLVED", battle.entries(), battle.votes(), winnerId, battle.createdAt(), battle.closesAt(), now);
                    return battles.save(resolved).flatMap(saved -> log(battle.loungeId(), "system", "battle.resolved", Map.of("battleId", saved.id(), "winnerTrackId", winner.track().id()))
                            .then(log(battle.loungeId(), "system", "ai.dj_announcement", Map.of("text", "The room chose " + winner.track().title() + " by " + winner.track().artist() + ". It moves into Next Up.", "trackId", winner.track().id())))
                            .thenReturn(saved).doOnNext(value -> liveRooms.publish(battle.loungeId(), "queue.updated", savedLounge.queue())).doOnNext(value -> liveRooms.publish(battle.loungeId(), "battle.resolved", value))
                            .doOnNext(value -> liveRooms.publish(battle.loungeId(), "ai.dj_announcement", Map.of("text", "The room chose " + winner.track().title() + " by " + winner.track().artist() + ". It moves into Next Up.", "trackId", winner.track().id()))));
                });
            }));
        });
    }

    @PostMapping("/interactions")
    public Mono<Interaction> recordInteraction(@RequestBody Map<String, Object> body,@AuthenticationPrincipal Jwt jwt) {
        String userId = jwt.getSubject(); String trackId = Objects.toString(body.get("trackId"), "").trim();
        double playedSeconds; try { playedSeconds = Double.parseDouble(Objects.toString(body.getOrDefault("playedSeconds", 0))); } catch (NumberFormatException e) { return Mono.error(badRequest("playedSeconds must be numeric.")); }
        if (userId.isBlank() || playedSeconds < 0) return Mono.error(badRequest("userId and non-negative playedSeconds are required."));
        return tracks.findById(trackId).switchIfEmpty(Mono.error(notFound("Track not found."))).flatMap(track -> {
            boolean completed = Boolean.parseBoolean(Objects.toString(body.get("completed"), "false")); boolean liked = Boolean.parseBoolean(Objects.toString(body.get("liked"), "false"));
            List<String> co = body.get("coListenedWith") instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
            return interactions.save(new Interaction(null, userId, trackId, playedSeconds, completed, liked, co, Instant.now()));
        });
    }

    @GetMapping("/interactions/mine")
    public Flux<Interaction> myInteractions(@AuthenticationPrincipal Jwt jwt) {
        return interactions.findByUserId(jwt.getSubject()).sort(Comparator.comparing(Interaction::createdAt).reversed());
    }

    @GetMapping("/recommendations")
    public Mono<List<Map<String,Object>>> recommendations(@AuthenticationPrincipal Jwt jwt) {
        String userId=jwt.getSubject();
        return Mono.zip(interactions.findByUserId(userId).collectList(), tracks.findAll().collectList()).flatMap(tuple -> {
            List<Interaction> history = tuple.getT1(); List<Track> catalog = tuple.getT2();
            if (catalog.isEmpty()) return Mono.just(List.of());
            List<Track> likedTracks = history.stream().filter(Interaction::liked).map(i -> catalog.stream().filter(t -> t.id().equals(i.trackId())).findFirst().orElse(null)).filter(Objects::nonNull).toList();
            Set<String> coUsers = new HashSet<>(); history.forEach(i -> coUsers.addAll(i.coListenedWith()));
            return interactions.findAll().filter(i -> coUsers.contains(i.userId()) && (i.liked() || i.completed())).collectList().map(collaborative -> {
                Set<String> collaborativeIds = new HashSet<>(); collaborative.forEach(i -> collaborativeIds.add(i.trackId()));
                double targetEnergy = likedTracks.isEmpty() ? .65 : likedTracks.stream().mapToDouble(Track::energy).average().orElse(.65);
                double targetValence = likedTracks.isEmpty() ? .65 : likedTracks.stream().mapToDouble(Track::valence).average().orElse(.65);
                return catalog.stream().filter(track -> likedTracks.stream().noneMatch(liked -> liked.id().equals(track.id())))
                        .map(track -> { double content = 1 - (Math.abs(track.energy()-targetEnergy)+Math.abs(track.valence()-targetValence))/2; double collab = collaborativeIds.contains(track.id()) ? 1 : 0;
                            double score = likedTracks.isEmpty() && collaborativeIds.isEmpty() ? track.energy()*.5 + track.valence()*.5 : .65*content + .35*collab;
                            return Map.<String,Object>of("track",track,"score",Math.round(score*1000.0)/1000.0,"reason",collab>0?"Liked by people you listened with":"Similar acoustic energy and valence"); })
                        .sorted(Comparator.comparingDouble(item -> -((Number)item.get("score")).doubleValue())).limit(10).toList();
            });
        });
    }

    @GetMapping("/lounge/{code}/analytics")
    public Mono<Map<String,Object>> loungeAnalytics(@PathVariable String code,@AuthenticationPrincipal Jwt jwt) {
        return findLounge(code).flatMap(lounge -> ensureMember(lounge,jwt).thenMany(eventLog.findByLoungeIdOrderByCreatedAtAsc(lounge.inviteCode())).collectList().map(events -> {
            Instant started = events.isEmpty() ? lounge.createdAt() : events.get(0).createdAt();
            Instant last = events.isEmpty() ? Instant.now() : events.get(events.size()-1).createdAt();
            long battlesCount = events.stream().filter(e -> e.type().equals("battle.opened")).count();
            long questions = events.stream().filter(e -> e.type().equals("ai.question")).count();
            int peakParticipants = events.stream().map(e -> e.payload().get("participantCount"))
                    .filter(Number.class::isInstance).map(Number.class::cast).mapToInt(Number::intValue)
                    .max().orElse(safeSet(lounge.participants()).size());
            List<Map<String,Object>> sentimentTimeline = events.stream().filter(e -> e.type().equals("sentiment.updated"))
                    .map(e -> Map.<String,Object>of("at",e.createdAt(),"score",e.payload().get("score"))).toList();
            return Map.<String,Object>ofEntries(Map.entry("loungeId",lounge.id()),Map.entry("inviteCode",lounge.inviteCode()),Map.entry("startedAt",started),Map.entry("lastEventAt",last),
                    Map.entry("durationSeconds",Duration.between(started,last).toSeconds()),Map.entry("participantCount",safeSet(lounge.participants()).size()),Map.entry("peakConcurrentParticipants",peakParticipants),Map.entry("soundclashBattles",battlesCount),Map.entry("aiQuestions",questions),Map.entry("sentimentTimeline",sentimentTimeline),Map.entry("eventCount",events.size()));
        }));
    }

    @GetMapping("/dashboard/{username}")
    public Mono<Map<String,Object>> dashboard(@PathVariable String username,@AuthenticationPrincipal Jwt jwt) {
        String identity=jwt.getClaimAsString("username");
        if(!Objects.equals(username,identity)&&!"ADMIN".equals(jwt.getClaimAsString("role")))return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN,"You can only view your own dashboard."));
        return Mono.zip(lounges.findAll().filter(l -> safeSet(l.participants()).contains(identity) || Objects.equals(l.hostId(),identity)).collectList(),
                interactions.findByUserId(jwt.getSubject()).collectList(),tracks.findAll().collectList()).map(tuple -> {
                    List<Lounge> history = tuple.getT1(); List<Interaction> profile = tuple.getT2(); List<Track> catalog=tuple.getT3();
                    List<Track> listened=profile.stream().map(Interaction::trackId).distinct()
                            .map(id->catalog.stream().filter(t->t.id().equals(id)).findFirst().orElse(null)).filter(Objects::nonNull).toList();
                    double averageBpm=listened.stream().mapToDouble(Track::bpm).average().orElse(0);
                    double minBpm=listened.stream().mapToDouble(Track::bpm).min().orElse(0);
                    double maxBpm=listened.stream().mapToDouble(Track::bpm).max().orElse(0);
                    double averageEnergy=listened.stream().mapToDouble(Track::energy).average().orElse(0);
                    double averageValence=listened.stream().mapToDouble(Track::valence).average().orElse(0);
                    Map<String,Long> keyCounts=new HashMap<>(); listened.forEach(track->keyCounts.merge(track.key(),1L,Long::sum));
                    List<String> preferredKeys=keyCounts.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed())
                            .limit(3).map(Map.Entry::getKey).toList();
                    long liked=profile.stream().filter(Interaction::liked).count();
                    double completion=profile.isEmpty()?0:profile.stream().filter(Interaction::completed).count()/(double)profile.size();
                    return Map.<String,Object>of("username",identity,"lounges",history,"interactionCount",profile.size(),"likedCount",liked,
                            "tasteProfile",Map.of("preferredCompletionRate",completion,"likedTrackCount",liked,"averageBpm",averageBpm,"minBpm",minBpm,"maxBpm",maxBpm,"preferredKeys",preferredKeys,"averageEnergy",averageEnergy,"averageValence",averageValence));
                });
    }

    @GetMapping("/health/queue")
    public Map<String,Object> queueHealth() { return Map.of("status","UP","gateway","reactive-websocket","checkedAt",Instant.now()); }

    private Mono<Lounge> findLounge(String code) { return lounges.findByInviteCode(code.toUpperCase(Locale.ROOT)).switchIfEmpty(Mono.error(notFound("Lounge not found."))); }
    private String username(Jwt jwt){return clean(jwt.getClaimAsString("username"),40);}
    private Mono<Void> ensureMember(Lounge lounge,Jwt jwt){
        if("ADMIN".equals(jwt.getClaimAsString("role"))||safeSet(lounge.participants()).contains(username(jwt)))return Mono.empty();
        return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN,"Join this lounge before using its features."));
    }
    private void requireRoomRole(Lounge lounge,Jwt jwt,Role... required){
        String user=username(jwt);if("ADMIN".equals(jwt.getClaimAsString("role")))return;
        Role role=safeRoles(lounge).getOrDefault(user,user.equals(lounge.hostId())?Role.HOST:Role.LISTENER);
        if(!RoomAccessPolicy.allows(role,Set.of(required)))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This action requires the room Host or a Co-DJ.");
    }
    private void ensureHostConnected(Lounge lounge){
        if(!liveRooms.isConnected(lounge.inviteCode(),lounge.hostId()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The Host is disconnected. Queue changes are paused until the Host reconnects.");
    }
    private Lounge copy(Lounge lounge,String nowPlaying,List<QueueItem> queue,Set<String> participants,double score){return copy(lounge,nowPlaying,queue,participants,safeRoles(lounge),score,Boolean.TRUE.equals(lounge.locked()),lounge.status(),lounge.endedAt());}
    private Lounge copy(Lounge lounge,String nowPlaying,List<QueueItem> queue,Set<String> participants,Map<String,Role> roles,double score,boolean locked,String status,Instant endedAt){return copy(lounge,nowPlaying,queue,participants,roles,score,locked,status,endedAt,lounge.hostId());}
    private Lounge copy(Lounge lounge,String nowPlaying,List<QueueItem> queue,Set<String> participants,Map<String,Role> roles,double score,boolean locked,String status,Instant endedAt,String hostId){return new Lounge(lounge.id(),lounge.name(),lounge.inviteCode(),hostId,lounge.vibe(),nowPlaying,queue,participants,roles,lounge.mutedParticipants()==null?Set.of():lounge.mutedParticipants(),score,capacity(lounge),locked,status,lounge.createdAt(),endedAt);}
    private Mono<Lounge> saveQueue(Lounge lounge,List<QueueItem> queue,String user,String type,Map<String,Object> payload) {
        List<QueueItem> positioned = new ArrayList<>(); for (int i=0;i<queue.size();i++){QueueItem item=queue.get(i);positioned.add(new QueueItem(item.id(),item.track(),item.addedBy(),item.votes(),i));}
        return lounges.save(copy(lounge,lounge.nowPlayingId(),positioned,safeSet(lounge.participants()),lounge.sentiment()))
                .flatMap(saved -> log(lounge.inviteCode(),user,type,payload).thenReturn(saved).doOnNext(value->liveRooms.publish(lounge.inviteCode(),"queue.updated",value.queue())));
    }
    private Mono<LoungeEvent> log(String code,String user,String type,Map<String,Object> payload) {
        return findLounge(code).flatMap(lounge -> eventLog.save(new LoungeEvent(null,lounge.inviteCode(),user,type,payload,Instant.now())));
    }
    private <T> Mono<T> locked(String code, java.util.function.Supplier<Mono<T>> action) {
        Semaphore lock = roomLocks.computeIfAbsent(code.toUpperCase(Locale.ROOT), ignored -> new Semaphore(1, true));
        return Mono.fromCallable(() -> { lock.acquire(); return true; })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(acquired -> Mono.defer(action).doFinally(signal -> lock.release()));
    }
    private Set<String> safeSet(Set<String> values) { return values == null ? new HashSet<>() : new HashSet<>(values); }
    private Map<String,Role> safeRoles(Lounge lounge){return lounge.participantRoles()==null?new HashMap<>():new HashMap<>(lounge.participantRoles());}
    private int capacity(Lounge lounge){return lounge.maxParticipants()==null||lounge.maxParticipants()<2?ROOM_CAPACITY:lounge.maxParticipants();}
    private String clean(String value,int limit) { if(value==null)return ""; String cleaned=value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "").trim(); return cleaned.length()>limit?cleaned.substring(0,limit):cleaned; }
    private ResponseStatusException badRequest(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
    private ResponseStatusException notFound(String message) { return new ResponseStatusException(HttpStatus.NOT_FOUND,message); }
    private String inviteCode() { return UUID.randomUUID().toString().replace("-", "").substring(0,8).toUpperCase(Locale.ROOT); }
}
