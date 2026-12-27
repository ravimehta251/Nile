package com.nile.candidate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import com.nile.db.OwnerWriteGuard;
import com.nile.note.NoteRepository;
import com.nile.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CandidateService {
    private final OwnerWriteGuard guard;
    private final NoteRepository notes;
    private final CandidateRepository candidates;
    private final PromiseParser parser;
    private final Clock clock;

    public CandidateService(OwnerWriteGuard guard, NoteRepository notes, CandidateRepository candidates,
                            PromiseParser parser, Clock clock) {
        this.guard = guard;
        this.notes = notes;
        this.candidates = candidates;
        this.parser = parser;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Candidate> extractCandidates(long ownerId, long noteId) {
        guard.lockOwnerForWrite(ownerId);
        var note = notes.requireNote(ownerId, noteId);
        if (note.isRevoked()) {
            throw ApiException.conflict("The note was revoked");
        }
        List<Candidate> saved = candidates.findCandidates(ownerId, noteId);
        if (!saved.isEmpty()) {
            return saved;
        }
        List<Candidate> extracted = new ArrayList<>();
        for (Proposal proposal : parser.extractCandidates(note, clock.getZone())) {
            extracted.add(candidates.insertCandidate(ownerId, proposal));
        }
        return extracted;
    }
}
