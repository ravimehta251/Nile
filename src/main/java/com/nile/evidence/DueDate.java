package com.nile.evidence;

import java.time.LocalDate;

public record DueDate(LocalDate value, SourceSpan source, boolean inferred) {}
