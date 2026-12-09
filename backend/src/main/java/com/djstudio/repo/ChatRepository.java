package com.djstudio.repo;

import com.djstudio.domain.Models.ChatMessage;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;

public interface ChatRepository extends ReactiveMongoRepository<ChatMessage, String> {}
