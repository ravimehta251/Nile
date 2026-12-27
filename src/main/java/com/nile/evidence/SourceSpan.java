package com.nile.evidence;

/** Zero-based UTF-16 offsets into the original note, with an exclusive end. */
public record SourceSpan(long noteId, int start, int end) {
    public SourceSpan {
        if (noteId <= 0 || start < 0 || end <= start) {
            throw new IllegalArgumentException("Invalid source span");
        }
    }
}
