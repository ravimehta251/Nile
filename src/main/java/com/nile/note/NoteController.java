package com.nile.note;

import java.util.ArrayList;
import java.util.List;

import com.nile.candidate.CandidateService;
import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/notes")
public class NoteController {
    private final NoteService notes;
    private final CandidateService candidates;

    public NoteController(NoteService notes, CandidateService candidates) {
        this.notes = notes;
        this.candidates = candidates;
    }

    public record SaveNote(@NotBlank @Size(max = 16000) String text) {}

    public record SavedNote(long id) {}

    public record CandidateResponse(long id, long noteId, String status, SourceSpan sentenceSource,
                                    SourcedValue<Long> promisor, SourcedValue<String> recipient,
                                    SourcedValue<String> item, DueDate dueDate) {}

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SavedNote> saveNote(
            @RequestHeader("X-User-Id") @Positive long ownerId, @Valid @RequestBody SaveNote request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(new SavedNote(notes.saveNote(ownerId, request.text())));
    }

    @PostMapping(value = "/{id}/extract", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<CandidateResponse> extractCandidates(
            @RequestHeader("X-User-Id") @Positive long ownerId, @PathVariable long id) {
        List<CandidateResponse> results = new ArrayList<>();
        for (var candidate : candidates.extractCandidates(ownerId, id)) {
            var proposal = candidate.proposal();
            results.add(new CandidateResponse(candidate.id(), id, "candidate", proposal.sentenceSource(),
                    new SourcedValue<>(ownerId, proposal.promisorSource()), proposal.recipient(),
                    proposal.item(), proposal.dueDate()));
        }
        return results;
    }

    @PostMapping("/{id}/revoke")
    public ResponseEntity<Void> revokeNote(
            @RequestHeader("X-User-Id") @Positive long ownerId, @PathVariable long id) {
        notes.revokeNote(ownerId, id);
        return ResponseEntity.noContent().build();
    }
}
