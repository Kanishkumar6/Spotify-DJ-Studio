package com.djstudio.repo;

import com.djstudio.domain.Models.Lounge;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;
import reactor.core.publisher.Mono;

public interface LoungeRepository extends ReactiveMongoRepository<Lounge, String> {
    Mono<Lounge> findByInviteCode(String code);
}
