package com.djstudio.realtime;

import com.djstudio.domain.Models.Event;
import com.djstudio.repo.LoungeRepository;
import com.djstudio.service.DjServices.LiveRooms;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Configuration
public class RoomWebSocket {
    private static final Logger log = LoggerFactory.getLogger(RoomWebSocket.class);
    @Bean
    SimpleUrlHandlerMapping wsMapping(LiveRooms rooms, LoungeRepository lounges, ObjectMapper mapper, ReactiveJwtDecoder jwtDecoder) {
        WebSocketHandler handler = session -> {
            String path = session.getHandshakeInfo().getUri().getPath();
            String code = path.substring(path.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT);
            String connectionId = UUID.randomUUID().toString();
            String token=org.springframework.web.util.UriComponentsBuilder.fromUri(session.getHandshakeInfo().getUri()).build().getQueryParams().getFirst("token");
            log.info("Room WebSocket handshake: lounge={}, tokenPresent={}",code,token!=null&&!token.isBlank());
            if(token==null||token.isBlank())return Mono.error(new IllegalArgumentException("A JWT is required for this WebSocket."));
            return jwtDecoder.decode(token).flatMap(jwt->lounges.findByInviteCode(code)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Lounge not found")))
                    .flatMap(lounge -> {
                        String username=jwt.getClaimAsString("username");
                        boolean admin="ADMIN".equals(jwt.getClaimAsString("role"));
                        if(!admin&&(lounge.participants()==null||!lounge.participants().contains(username)))return Mono.error(new IllegalArgumentException("Join the lounge before opening its WebSocket."));
                        int participants = lounge.participants() == null ? 0 : lounge.participants().size();
                        var snapshot = mapper.valueToTree(new Event("lounge.snapshot", lounge, Instant.now())).toString();
                        Flux<Event> roomEvents = rooms.events(code).takeUntil(event -> event.type().equals("participant.removed")
                                && event.data() instanceof Map<?,?> data && username.equals(data.get("username")));
                        Flux<WebSocketMessage> outgoing = Flux.concat(
                                Mono.just(session.textMessage(snapshot)),
                                Mono.just(session.textMessage(mapper.valueToTree(new Event("presence.snapshot", Map.of("users", rooms.onlineUsers(code)), Instant.now())).toString())),
                                roomEvents.map(event -> session.textMessage(mapper.valueToTree(event).toString())));
                        rooms.connected(code, username);
                        log.info("WebSocket connected: lounge={}, user={}", code, username);
                        rooms.publish(code, "presence.joined", Map.of("connectionId", connectionId, "username", username, "participantCount", participants));
                        Flux<WebSocketMessage> incoming = session.receive().doOnNext(message -> {
                            try {
                                var payload = mapper.readTree(message.getPayloadAsText());
                                String type = payload.path("type").asText();
                                var data = payload.path("data");
                                if ("chat.typing".equals(type)) {
                                    rooms.publish(code, type, Map.of("username", username, "typing", data.path("typing").asBoolean(false)));
                                } else if ("chat.reaction".equals(type)) {
                                    String emoji = data.path("emoji").asText("");
                                    if (Set.of("🔥", "👍", "❤️", "🎵").contains(emoji)) rooms.publish(code, type, Map.of("username", username, "emoji", emoji));
                                }
                            } catch (Exception ignored) { /* Ignore malformed client events. */ }
                        });
                        return session.send(outgoing).and(incoming.then())
                                .doFinally(signal -> { log.info("WebSocket disconnected: lounge={}, user={}, signal={}",code,username,signal);rooms.disconnected(code, username); rooms.publish(code, "presence.left", Map.of("connectionId", connectionId, "username", username, "online", rooms.isConnected(code, username))); });
                    })).onErrorResume(error->{log.warn("Room WebSocket closed for lounge {}: {}",code,error.getMessage());return session.close(CloseStatus.SERVER_ERROR);});
        };
        var mapping = new SimpleUrlHandlerMapping();
        mapping.setUrlMap(Map.of("/ws/lounge/{code}", handler));
        mapping.setOrder(-1);
        return mapping;
    }

    @Bean
    WebSocketHandlerAdapter handlerAdapter() { return new WebSocketHandlerAdapter(); }
}
