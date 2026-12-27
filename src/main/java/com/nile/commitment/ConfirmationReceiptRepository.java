package com.nile.commitment;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ConfirmationReceiptRepository {
    private final JdbcTemplate jdbc;

    ConfirmationReceiptRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<ConfirmationReceipt> findReceipt(long ownerId, String key) {
        return jdbc.query("""
                SELECT candidate_id, accepted, http_status, etag, commitment_id, task_id, status, task_status, version
                FROM confirmation_receipt WHERE owner_id = ? AND idempotency_key = ?
                """, (row, index) -> new ConfirmationReceipt(row.getLong("candidate_id"), row.getBoolean("accepted"),
                row.getInt("http_status"), row.getString("etag"),
                new Confirmation(row.getLong("commitment_id"), row.getLong("task_id"), row.getString("status"),
                        row.getString("task_status"), row.getLong("version"))),
                ownerId, key.getBytes(StandardCharsets.US_ASCII)).stream().findFirst();
    }

    void saveReceipt(long ownerId, String key, ConfirmationReceipt receipt) {
        var result = receipt.result();
        jdbc.update("""
                INSERT INTO confirmation_receipt (owner_id, idempotency_key, candidate_id, accepted,
                    commitment_id, task_id, http_status, status, task_status, version, etag)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ownerId, key.getBytes(StandardCharsets.US_ASCII), receipt.candidateId(), receipt.accepted(),
                result.commitmentId(), result.taskId(), receipt.httpStatus(), result.status(), result.taskStatus(),
                result.version(), receipt.etag());
    }
}
