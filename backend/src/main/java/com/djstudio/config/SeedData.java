package com.djstudio.config;

import com.djstudio.domain.Models.*;
import com.djstudio.repo.TrackRepository;
import com.djstudio.repo.UserRepository;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
public class SeedData {
    @Bean
    CommandLineRunner seedTracks(TrackRepository tracks) {
        return args -> {
            // Retire the earlier placeholder entries that used commercial track names without audio.
            List<String> oldNames = List.of("Midnight City", "Tadow", "Sunset Lover", "A Walk");
            tracks.findAll().filter(track -> oldNames.contains(track.title())).flatMap(tracks::delete).then().block();
            List<Track> current = tracks.findAll().collectList().block();
            Set<String> existing = new HashSet<>();
            current.forEach(track -> existing.add(track.title()));
            List<Track> samples = List.of(
                    new Track(null, "Neon Tide", "Nori Vale", "DJ Studio Sessions", "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?w=500", "", 100, "8A", .62, .66, List.of("electronic", "night"), Map.of("artistBio", "Nori Vale is a fictional electronic producer created for the DJ Studio sample catalog.", "mood", "A steady, neon-toned opener.")),
                    new Track(null, "Glass Harbor", "Nori Vale", "DJ Studio Sessions", "https://images.unsplash.com/photo-1500530855697-b586d89ba3ee?w=500", "", 104, "9A", .72, .74, List.of("electronic", "uplifting"), Map.of("artistBio", "Nori Vale is a fictional electronic producer created for the DJ Studio sample catalog.", "mood", "A brighter follow-up with a gentle energy lift.")),
                    new Track(null, "Dawn Signal", "Luma Field", "DJ Studio Sessions", "https://images.unsplash.com/photo-1470770841072-f978cf4d019e?w=500", "", 98, "8B", .48, .70, List.of("ambient", "warm"), Map.of("artistBio", "Luma Field is a fictional ambient artist created for the DJ Studio sample catalog.", "mood", "A warm landing with a softer energy curve.")),
                    playableTrack());
            List<Track> missing = samples.stream().filter(track -> !existing.contains(track.title())).toList();
            if (!missing.isEmpty()) tracks.saveAll(missing).blockLast();
        };
    }

    @Bean
    CommandLineRunner bootstrapAdmin(UserRepository users, Environment environment) {
        return args -> {
            String username = environment.getProperty("BOOTSTRAP_ADMIN_USERNAME");
            String password = environment.getProperty("BOOTSTRAP_ADMIN_PASSWORD");
            if (username == null || username.isBlank() || password == null || password.length() < 12) return;
            if (users.findByUsername(username).blockOptional().isPresent()) return;
            users.save(new User(null, username, new BCryptPasswordEncoder().encode(password), Role.ADMIN, Instant.now())).block();
        };
    }

    private static Track playableTrack() {
        return new Track(null, "Endless Space", "SolusLunes", "Independent single",
                "https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=500",
                "https://upload.wikimedia.org/wikipedia/commons/3/36/SolusLunes_-_Solus-_Endless_Space_%28cc-by-3.0%29.mp3",
                100, "8A", .45, .62, List.of("ambient", "demo", "chill"),
                Map.of("artistBio", "SolusLunes created this ambient instrumental.", "mood", "Slow, calm and spacious.",
                        "license", "CC BY 3.0", "credit", "SolusLunes — Endless Space, Wikimedia Commons"));
    }
}
