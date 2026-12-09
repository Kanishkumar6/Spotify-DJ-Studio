package com.djstudio.service;

import static org.junit.jupiter.api.Assertions.*;
import com.djstudio.domain.Models.Mood;
import org.junit.jupiter.api.Test;

class SentimentEngineTest {
    private final DjServices.SentimentEngine engine = new DjServices.SentimentEngine();

    @Test void classifiesPositiveNegativeAndNeutralChat() {
        assertEquals(Mood.POSITIVE, engine.classify("Love this vibe, amazing!"));
        assertEquals(Mood.NEGATIVE, engine.classify("This is boring, stop."));
        assertEquals(Mood.NEUTRAL, engine.classify("The next song is at 100 BPM."));
    }

    @Test void rollingWindowMovesWithTheRoomToneAndStaysBounded() {
        assertEquals(1.0, engine.add("room-a", "great vibe"));
        assertEquals(0.5, engine.add("room-a", "the queue is next"));
        assertEquals(0.0, engine.add("room-a", "boring song"), 0.0001);
        for (int i = 0; i < 40; i++) engine.add("room-a", "bad and boring");
        assertEquals(-1.0, engine.add("room-a", "awful"), 0.0001);
        assertEquals(0.0, engine.add("room-b", "neutral statement"));
    }
}
