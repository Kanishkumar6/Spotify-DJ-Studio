package com.djstudio.repo;

import com.djstudio.domain.Models.Track;
import org.springframework.data.mongodb.repository.ReactiveMongoRepository;

public interface TrackRepository extends ReactiveMongoRepository<Track, String> {}
