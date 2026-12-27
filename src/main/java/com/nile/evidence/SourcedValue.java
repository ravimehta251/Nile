package com.nile.evidence;

public record SourcedValue<T>(T value, SourceSpan source) {}
