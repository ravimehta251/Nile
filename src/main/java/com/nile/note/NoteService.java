package com.nile.note;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import com.nile.db.OwnerWriteGuard;
import com.nile.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NoteService {
    private final OwnerWriteGuard guard;
    private final NoteRepository notes;
    private final Clock clock;

    public NoteService(OwnerWriteGuard guard, NoteRepository notes, Clock clock) {
        this.guard = guard;
        this.notes = notes;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long saveNote(long ownerId, String text) {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
            throw ApiException.badRequest("Note text must contain valid Unicode");
        }
        guard.lockOwnerForWrite(ownerId);
        return notes.insertNote(ownerId, text, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revokeNote(long ownerId, long noteId) {
        guard.lockOwnerForWrite(ownerId);
        notes.requireNote(ownerId, noteId);
        notes.revokeNote(ownerId, noteId, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }
}
