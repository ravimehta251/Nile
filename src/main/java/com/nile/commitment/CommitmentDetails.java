package com.nile.commitment;

import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;

public record CommitmentDetails(long commitmentId, long taskId, long version, String status, String taskStatus,
                                SourceSpan sentenceSource, SourcedValue<Long> promisor,
                                SourcedValue<String> recipient, SourcedValue<String> item, DueDate dueDate) {}
