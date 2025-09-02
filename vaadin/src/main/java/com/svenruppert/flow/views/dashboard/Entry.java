package com.svenruppert.flow.views.dashboard;

import java.time.Instant;

// --- Datenmodell auf Client-Seite ---
public record Entry(long seq, Instant ts, String text) { }