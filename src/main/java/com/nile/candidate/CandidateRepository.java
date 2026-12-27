package com.nile.candidate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import com.nile.db.GeneratedId;
import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;
import com.nile.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CandidateRepository {
    private final JdbcTemplate jdbc;

    public CandidateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Candidate> findCandidates(long ownerId, long noteId) {
        return jdbc.query("""
                SELECT * FROM candidate WHERE owner_id = ? AND note_id = ? ORDER BY sentence_start, sentence_end
                """, CandidateRepository::readCandidate, ownerId, noteId);
    }

    public Candidate requireCandidate(long ownerId, long candidateId) {
        return jdbc.query("SELECT * FROM candidate WHERE owner_id = ? AND id = ?",
                CandidateRepository::readCandidate, ownerId, candidateId)
                .stream().findFirst().orElseThrow(ApiException::notFound);
    }

    public Candidate insertCandidate(long ownerId, Proposal proposal) {
        var sentence = proposal.sentenceSource();
        var promisor = proposal.promisorSource();
        var recipient = proposal.recipient();
        var item = proposal.item();
        var date = proposal.dueDate();
        long id = GeneratedId.insert(jdbc, """
                INSERT INTO candidate (owner_id, note_id, sentence_start, sentence_end, promisor_start, promisor_end,
                    recipient, recipient_start, recipient_end, item, item_start, item_end,
                    due_date, due_date_start, due_date_end, due_date_inferred)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ownerId, sentence.noteId(), sentence.start(), sentence.end(), promisor.start(), promisor.end(),
                recipient.value(), recipient.source().start(), recipient.source().end(),
                item.value(), item.source().start(), item.source().end(),
                date.value(), date.source().start(), date.source().end(), date.inferred());
        return new Candidate(id, proposal);
    }

    private static Candidate readCandidate(ResultSet row, int index) throws SQLException {
        long noteId = row.getLong("note_id");
        var proposal = new Proposal(span(row, noteId, "sentence"), span(row, noteId, "promisor"),
                new SourcedValue<>(row.getString("recipient"), span(row, noteId, "recipient")),
                new SourcedValue<>(row.getString("item"), span(row, noteId, "item")),
                new DueDate(row.getObject("due_date", LocalDate.class), span(row, noteId, "due_date"),
                        row.getBoolean("due_date_inferred")));
        return new Candidate(row.getLong("id"), proposal);
    }

    private static SourceSpan span(ResultSet row, long noteId, String field) throws SQLException {
        return new SourceSpan(noteId, row.getInt(field + "_start"), row.getInt(field + "_end"));
    }
}
