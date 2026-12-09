package com.djstudio.repo;

import com.djstudio.domain.Models.RefreshSession;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;
import reactor.core.publisher.Mono;

public interface RefreshSessionRepository extends ReactiveMongoRepository<RefreshSession,String> {
    Mono<RefreshSession> findByTokenHash(String tokenHash);
}
