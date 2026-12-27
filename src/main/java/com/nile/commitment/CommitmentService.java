package com.nile.commitment;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

import com.nile.candidate.CandidateRepository;
import com.nile.candidate.PromiseParser;
import com.nile.db.OwnerWriteGuard;
import com.nile.note.NoteRepository;
import com.nile.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommitmentService {
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[\\x21-\\x2B\\x2D-\\x7E]{1,128}");
    private static final Pattern STRONG_VERSION = Pattern.compile("\"[1-9][0-9]{0,18}\"");

    private final OwnerWriteGuard guard;
    private final NoteRepository notes;
    private final CandidateRepository candidates;
    private final CommitmentRepository commitments;
    private final ConfirmationReceiptRepository receipts;
    private final PromiseParser parser;
    private final Clock clock;

    CommitmentService(OwnerWriteGuard guard, NoteRepository notes, CandidateRepository candidates,
                      CommitmentRepository commitments, ConfirmationReceiptRepository receipts,
                      PromiseParser parser, Clock clock) {
        this.guard = guard;
        this.notes = notes;
        this.candidates = candidates;
        this.commitments = commitments;
        this.receipts = receipts;
        this.parser = parser;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConfirmationReceipt confirmCandidate(long ownerId, long candidateId, String key, boolean accept) {
        guard.lockOwnerForWrite(ownerId);
        var candidate = candidates.requireCandidate(ownerId, candidateId);
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw ApiException.badRequest("Idempotency-Key must have 1 to 128 visible ASCII characters without commas");
        }

        var savedReceipt = receipts.findReceipt(ownerId, key);
        if (savedReceipt.isPresent()) {
            var receipt = savedReceipt.get();
            if (receipt.candidateId() != candidateId || receipt.accepted() != accept) {
                throw ApiException.conflict("Idempotency-Key was used for a different confirmation");
            }
            return receipt;
        }
        if (!accept) {
            throw ApiException.badRequest("Explicit acceptance is required");
        }

        var proposal = candidate.proposal();
        var original = notes.requireNote(ownerId, proposal.sentenceSource().noteId());
        if (original.isRevoked()) {
            throw ApiException.conflict("The original promise evidence is unavailable");
        }

        var existingTask = commitments.findFollowUpTask(ownerId, candidateId);
        FollowUpTask task;
        if (existingTask.isPresent()) {
            task = existingTask.get();
        } else {
            long commitmentId = commitments.insertCommitment(ownerId, candidateId, proposal.dueDate());
            task = commitments.insertFollowUpTask(ownerId, commitmentId);
        }
        var receipt = ConfirmationReceipt.created(candidateId, task.commitmentId(), task.id());
        receipts.saveReceipt(ownerId, key, receipt);
        return receipt;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommitmentDetails changeDueDate(long ownerId, long commitmentId, String ifMatch,
                                           String requestedDate, long sourceNoteId) {
        guard.lockOwnerForWrite(ownerId);
        var commitment = commitments.requireCommitment(ownerId, commitmentId);
        long expectedVersion = requireVersion(ifMatch);
        if (commitment.version() != expectedVersion) {
            throw staleCommitment();
        }

        var original = notes.requireNote(ownerId, commitment.originalNoteId());
        var currentSource = notes.requireNote(ownerId, commitment.dateNoteId());
        var correction = notes.requireNote(ownerId, sourceNoteId);
        if (original.isRevoked() || correction.isRevoked()) {
            throw ApiException.conflict("The original promise or the proposed date source was revoked");
        }
        if (!correction.wasCreatedAfter(currentSource)) {
            throw ApiException.badRequest("The date source must be newer than the current date source");
        }
        var dueDate = parser.extractCorrection(correction)
                .filter(date -> date.value().toString().equals(requestedDate))
                .orElseThrow(() -> ApiException.badRequest("The note must supply the requested date explicitly"));
        if (commitments.changeDueDate(ownerId, commitmentId, expectedVersion, dueDate) != 1) {
            throw staleCommitment();
        }
        return commitments.getDetails(ownerId, commitmentId);
    }

    public List<CommitmentDetails> getBrief(long ownerId) {
        return commitments.findDueToday(ownerId, LocalDate.now(clock));
    }

    private static long requireVersion(String ifMatch) {
        if (ifMatch == null) {
            throw new ApiException(HttpStatus.PRECONDITION_REQUIRED, "If-Match is required");
        }
        if (STRONG_VERSION.matcher(ifMatch).matches()) {
            try {
                return Long.parseLong(ifMatch.substring(1, ifMatch.length() - 1));
            } catch (NumberFormatException outOfRange) {
                throw ApiException.badRequest("If-Match version is outside the supported range");
            }
        }
        throw ApiException.badRequest("If-Match must be a strong quoted positive version");
    }

    private static ApiException staleCommitment() {
        return new ApiException(HttpStatus.PRECONDITION_FAILED, "The commitment version has changed");
    }
}
