package com.djstudio.repo;

import com.djstudio.domain.Models.Battle;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

public interface BattleRepository extends ReactiveMongoRepository<Battle, String> {
    Mono<Battle> findFirstByLoungeIdAndStatus(String loungeId, String status);
    Flux<Battle> findByLoungeIdOrderByCreatedAtDesc(String loungeId);
}
