package com.svenruppert.rest;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

// --- Datenmodell ---
public record Entry(long seq, Instant ts, String text) {
  @NotNull
  @Override
  public String toString() {
    return seq + "|" + DateTimeFormatter.ISO_INSTANT.format(ts) + "|" + text;
  }
}