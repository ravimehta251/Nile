package com.nile.note;

import java.time.LocalDateTime;

public record Note(long id, String text, LocalDateTime createdAt, LocalDateTime revokedAt) {
    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean wasCreatedAfter(Note other) {
        int order = createdAt.compareTo(other.createdAt);
        return order > 0 || (order == 0 && id > other.id);
    }
}
