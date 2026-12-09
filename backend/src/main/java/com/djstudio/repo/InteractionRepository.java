package com.djstudio.repo;

import com.djstudio.domain.Models.Interaction;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;
import reactor.core.publisher.Flux;

public interface InteractionRepository extends ReactiveMongoRepository<Interaction, String> {
    Flux<Interaction> findByUserId(String userId);
    Flux<Interaction> findByTrackId(String trackId);
}
