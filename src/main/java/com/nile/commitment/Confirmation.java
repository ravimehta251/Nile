package com.nile.commitment;

public record Confirmation(long commitmentId, long taskId, String status, String taskStatus, long version) {}
