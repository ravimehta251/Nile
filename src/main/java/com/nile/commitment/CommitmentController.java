package com.nile.commitment;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CommitmentController {
    private final CommitmentService commitments;

    public CommitmentController(CommitmentService commitments) {
        this.commitments = commitments;
    }

    public record AcceptCandidate(@NotNull Boolean accept) {}

    public record ChangeDueDate(@NotNull @Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String dueDate,
                                @NotNull @Positive Long sourceNoteId) {}

    @PostMapping(value = "/candidates/{id}/confirm", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Confirmation> confirmCandidate(
            @RequestHeader("X-User-Id") @Positive long ownerId, @PathVariable long id,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody AcceptCandidate request) {
        var receipt = commitments.confirmCandidate(ownerId, id, key, request.accept());
        return ResponseEntity.status(receipt.httpStatus()).eTag(receipt.etag()).body(receipt.result());
    }

    @PatchMapping(value = "/commitments/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CommitmentDetails> changeDueDate(
            @RequestHeader("X-User-Id") @Positive long ownerId, @PathVariable long id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ChangeDueDate request) {
        var updated = commitments.changeDueDate(ownerId, id, ifMatch, request.dueDate(), request.sourceNoteId());
        return ResponseEntity.ok().eTag(Long.toString(updated.version())).body(updated);
    }

    @GetMapping(value = "/brief", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<CommitmentDetails> getBrief(@RequestHeader("X-User-Id") @Positive long ownerId) {
        return commitments.getBrief(ownerId);
    }
}
