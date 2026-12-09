package com.djstudio.service;

import static org.junit.jupiter.api.Assertions.*;
import com.djstudio.domain.Models.QueueItem;
import com.djstudio.domain.Models.Track;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QueueStateTest {
    private QueueItem item(String id, int votes, long position) {
        Track track = new Track(id, id, "artist", "album", "", "", 100, "8A", .5, .5, List.of(), Map.of());
        return new QueueItem(id, track, "listener", votes, position);
    }

    @Test void votePromotesByCountAndKeepsExistingOrderForTies() {
        List<QueueItem> result = QueueState.vote(List.of(item("a", 0, 0), item("b", 1, 1), item("c", 1, 2)), "a");
        assertEquals(List.of("a", "b", "c"), result.stream().map(QueueItem::id).toList());
        assertEquals(List.of(0L, 1L, 2L), result.stream().map(QueueItem::position).toList());
    }

    @Test void rejectsUnknownQueueEntry() {
        assertThrows(IllegalArgumentException.class, () -> QueueState.vote(List.of(item("a", 0, 0)), "missing"));
    }
}
