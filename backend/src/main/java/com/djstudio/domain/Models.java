package com.djstudio.domain;

import java.time.Instant;
import java.util.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

public final class Models {
    private Models() {}
    public enum Role { LISTENER, CO_DJ, HOST, ADMIN }
    public enum Mood { POSITIVE, NEUTRAL, NEGATIVE }
    @Document("users") public record User(@Id String id, String username, String passwordHash, Role role, Instant createdAt) {}
    @Document("tracks") public record Track(@Id String id, String title, String artist, String album, String artwork, String audioUrl, double bpm, String key, double energy, double valence, List<String> tags, Map<String,String> lore) {}
    public record QueueItem(String id, Track track, String addedBy, int votes, long position) {}
    @Document("lounges") public record Lounge(@Id String id, String name, String inviteCode, String hostId, String vibe, String nowPlayingId, List<QueueItem> queue, Set<String> participants, Map<String,Role> participantRoles, Set<String> mutedParticipants, double sentiment, Integer maxParticipants, Boolean locked, String status, Instant createdAt, Instant endedAt) {}
    @Document("chat_messages") public record ChatMessage(@Id String id, String loungeId, String userId, String username, String message, Mood mood, Instant createdAt) {}
    @Document("battles") public record Battle(@Id String id, String loungeId, String status, List<QueueItem> entries, Map<String,String> votes, String winnerId, Instant createdAt, Instant closesAt, Instant resolvedAt) {}
    @Document("interactions") public record Interaction(@Id String id, String userId, String trackId, double playedSeconds, boolean completed, boolean liked, List<String> coListenedWith, Instant createdAt) {}
    @Document("lounge_events") public record LoungeEvent(@Id String id, String loungeId, String userId, String type, Map<String,Object> payload, Instant createdAt) {}
    @Document("refresh_sessions") public record RefreshSession(@Id String id, String userId, String tokenHash, Instant expiresAt, Instant createdAt) {}
    public record Event(String type, Object data, Instant at) {}
}
