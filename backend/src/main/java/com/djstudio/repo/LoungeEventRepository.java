package com.djstudio.repo;

import com.djstudio.domain.Models.LoungeEvent;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;
import reactor.core.publisher.Flux;

public interface LoungeEventRepository extends ReactiveMongoRepository<LoungeEvent, String> {
    Flux<LoungeEvent> findByLoungeIdOrderByCreatedAtAsc(String loungeId);
    Flux<LoungeEvent> findByUserId(String userId);
}
