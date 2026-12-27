package com.nile.commitment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.nile.db.GeneratedId;
import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;
import com.nile.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CommitmentRepository {
    record Commitment(long version, long originalNoteId, long dateNoteId) {}

    private static final String DETAILS = """
            SELECT c.id, c.owner_id, c.version, t.id AS task_id, t.status AS task_status,
                   a.note_id AS original_note_id, a.sentence_start, a.sentence_end, a.promisor_start, a.promisor_end,
                   a.recipient, a.recipient_start, a.recipient_end, a.item, a.item_start, a.item_end,
                   d.due_date, d.note_id AS date_note_id, d.start_offset, d.end_offset, d.inferred
            FROM commitment c
            JOIN candidate a ON a.owner_id = c.owner_id AND a.id = c.candidate_id
            JOIN note original ON original.owner_id = a.owner_id AND original.id = a.note_id
            JOIN current_commitment_due_date d ON d.owner_id = c.owner_id AND d.commitment_id = c.id
            JOIN follow_up_task t ON t.owner_id = c.owner_id AND t.commitment_id = c.id
            WHERE c.owner_id = ? AND original.revoked_at IS NULL AND d.evidence_status = 'supported'
            """;

    private final JdbcTemplate jdbc;

    CommitmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<FollowUpTask> findFollowUpTask(long ownerId, long candidateId) {
        return jdbc.query("""
                SELECT t.id, t.commitment_id FROM commitment c
                JOIN follow_up_task t ON t.owner_id = c.owner_id AND t.commitment_id = c.id
                WHERE c.owner_id = ? AND c.candidate_id = ?
                """, (row, index) -> new FollowUpTask(row.getLong("id"), row.getLong("commitment_id")),
                ownerId, candidateId).stream().findFirst();
    }

    long insertCommitment(long ownerId, long candidateId, DueDate dueDate) {
        var source = dueDate.source();
        return GeneratedId.insert(jdbc, """
                INSERT INTO commitment (owner_id, candidate_id, due_date, due_date_note_id,
                    due_date_start, due_date_end, due_date_inferred) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, ownerId, candidateId, dueDate.value(), source.noteId(),
                source.start(), source.end(), dueDate.inferred());
    }

    FollowUpTask insertFollowUpTask(long ownerId, long commitmentId) {
        long id = GeneratedId.insert(jdbc,
                "INSERT INTO follow_up_task (owner_id, commitment_id) VALUES (?, ?)", ownerId, commitmentId);
        return new FollowUpTask(id, commitmentId);
    }

    Commitment requireCommitment(long ownerId, long commitmentId) {
        return jdbc.query("""
                SELECT c.version, a.note_id, c.due_date_note_id FROM commitment c
                JOIN candidate a ON a.owner_id = c.owner_id AND a.id = c.candidate_id
                WHERE c.owner_id = ? AND c.id = ?
                """, (row, index) -> new Commitment(row.getLong("version"), row.getLong("note_id"),
                row.getLong("due_date_note_id")),
                ownerId, commitmentId).stream().findFirst().orElseThrow(ApiException::notFound);
    }

    int changeDueDate(long ownerId, long commitmentId, long expectedVersion, DueDate dueDate) {
        var source = dueDate.source();
        return jdbc.update("""
                UPDATE commitment SET due_date = ?, due_date_note_id = ?, due_date_start = ?, due_date_end = ?,
                    due_date_inferred = ?, version = version + 1
                WHERE owner_id = ? AND id = ? AND version = ?
                """, dueDate.value(), source.noteId(), source.start(), source.end(), dueDate.inferred(),
                ownerId, commitmentId, expectedVersion);
    }

    CommitmentDetails getDetails(long ownerId, long commitmentId) {
        return jdbc.query(DETAILS + " AND c.id = ?", CommitmentRepository::readDetails, ownerId, commitmentId)
                .getFirst();
    }

    List<CommitmentDetails> findDueToday(long ownerId, LocalDate today) {
        return jdbc.query(DETAILS + " AND c.due_date = ? ORDER BY c.id", CommitmentRepository::readDetails,
                ownerId, today);
    }

    private static CommitmentDetails readDetails(ResultSet row, int index) throws SQLException {
        long originalNoteId = row.getLong("original_note_id");
        // A correction proves a date only. DETAILS also requires the original promise to be live.
        return new CommitmentDetails(row.getLong("id"), row.getLong("task_id"), row.getLong("version"),
                "confirmed", row.getString("task_status"), span(row, originalNoteId, "sentence"),
                new SourcedValue<>(row.getLong("owner_id"), span(row, originalNoteId, "promisor")),
                new SourcedValue<>(row.getString("recipient"), span(row, originalNoteId, "recipient")),
                new SourcedValue<>(row.getString("item"), span(row, originalNoteId, "item")),
                new DueDate(row.getObject("due_date", LocalDate.class),
                        new SourceSpan(row.getLong("date_note_id"), row.getInt("start_offset"),
                                row.getInt("end_offset")), row.getBoolean("inferred")));
    }

    private static SourceSpan span(ResultSet row, long noteId, String field) throws SQLException {
        return new SourceSpan(noteId, row.getInt(field + "_start"), row.getInt(field + "_end"));
    }
}
