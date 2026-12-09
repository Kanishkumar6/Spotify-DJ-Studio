package com.djstudio.service;

import com.djstudio.domain.Models.QueueItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Deterministic vote update and stable ordering for a lounge's shared queue. */
public final class QueueState {
    private QueueState() {}

    public static List<QueueItem> vote(List<QueueItem> current, String itemId) {
        List<QueueItem> updated = new ArrayList<>(current.size());
        boolean found = false;
        for (QueueItem item : current) {
            if (item.id().equals(itemId)) {
                updated.add(new QueueItem(item.id(), item.track(), item.addedBy(), item.votes() + 1, item.position()));
                found = true;
            } else updated.add(item);
        }
        if (!found) throw new IllegalArgumentException("Queue item not found.");
        updated.sort(Comparator.comparingInt(QueueItem::votes).reversed().thenComparingLong(QueueItem::position));
        List<QueueItem> ranked = new ArrayList<>(updated.size());
        for (int i = 0; i < updated.size(); i++) {
            QueueItem item = updated.get(i);
            ranked.add(new QueueItem(item.id(), item.track(), item.addedBy(), item.votes(), i));
        }
        return ranked;
    }
}
