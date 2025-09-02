package com.svenruppert.flow.views.dashboard;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// --- REST-Client für /data ---
public final class DataClient {

  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(5)).build();
  private final String baseUrl;

  public DataClient(String baseUrl) {
    this.baseUrl = baseUrl;
  }

  // Serverformat: seq|ISO-TS|text pro Zeile
  private static List<Entry> parse(String body)
      throws IOException {
    List<Entry> out = new ArrayList<>();
    if (body == null || body.isBlank()) return out;
    String[] lines = body.split("\\R");
    for (String line : lines) {
      if (line.isBlank()) continue;
      String[] parts = line.split("\\|", 3);
      if (parts.length < 3) continue;
      long seq = Long.parseLong(parts[0]);
      Instant ts = Instant.parse(parts[1]);
      String text = parts[2];
      out.add(new Entry(seq, ts, text));
    }
    return out;
  }

  public List<Entry> fetchSince(long since) {
    String url = baseUrl + "?since=" + since;
    return fetch(url);
  }

  public List<Entry> fetchLastN(int n) {
    String url = baseUrl + "?lastN=" + n;
    return fetch(url);
  }

  private List<Entry> fetch(String url) {
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(5)).GET().build();
      HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() != 200) return List.of();
      return parse(resp.body());
    } catch (Exception e) {
      return List.of();
    }
  }
}