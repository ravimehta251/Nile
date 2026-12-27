package com.nile.note;

import java.time.LocalDateTime;

import com.nile.db.GeneratedId;
import com.nile.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NoteRepository {
    private final JdbcTemplate jdbc;

    public NoteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertNote(long ownerId, String text, LocalDateTime createdAt) {
        return GeneratedId.insert(jdbc,
                "INSERT INTO note (owner_id, note_text, created_at) VALUES (?, ?, ?)",
                ownerId, text, createdAt);
    }

    public Note requireNote(long ownerId, long noteId) {
        return jdbc.query("""
                SELECT id, note_text, created_at, revoked_at FROM note WHERE owner_id = ? AND id = ?
                """, (row, index) -> new Note(row.getLong("id"), row.getString("note_text"),
                row.getObject("created_at", LocalDateTime.class), row.getObject("revoked_at", LocalDateTime.class)),
                ownerId, noteId).stream().findFirst().orElseThrow(ApiException::notFound);
    }

    public void revokeNote(long ownerId, long noteId, LocalDateTime revokedAt) {
        jdbc.update("UPDATE note SET revoked_at = ? WHERE owner_id = ? AND id = ? AND revoked_at IS NULL",
                revokedAt, ownerId, noteId);
    }
}
