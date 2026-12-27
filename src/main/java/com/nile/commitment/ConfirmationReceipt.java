package com.nile.commitment;

public record ConfirmationReceipt(long candidateId, boolean accepted, int httpStatus, String etag,
                                  Confirmation result) {
    static ConfirmationReceipt created(long candidateId, long commitmentId, long taskId) {
        return new ConfirmationReceipt(candidateId, true, 201, "\"1\"",
                new Confirmation(commitmentId, taskId, "confirmed", "open", 1));
    }
}
