package com.nile.candidate;

import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;

public record Proposal(SourceSpan sentenceSource, SourceSpan promisorSource, SourcedValue<String> recipient,
                       SourcedValue<String> item, DueDate dueDate) {}
