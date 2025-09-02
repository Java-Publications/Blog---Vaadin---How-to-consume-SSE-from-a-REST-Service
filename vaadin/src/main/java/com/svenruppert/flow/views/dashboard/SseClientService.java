package com.svenruppert.flow.views.dashboard;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

// --- SSE-Client (serverseitig) ---
public final class SseClientService {

  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(5)).build();
  private final String url;
  private final List<Listener> listeners = new CopyOnWriteArrayList<>();
  private volatile boolean running = false;

  public SseClientService(String url) {
    this.url = Objects.requireNonNull(url);
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException ignored) {
    }
  }

  public void addListener(Listener l) {
    listeners.add(l);
    ensureLoop();
  }

  public void removeListener(Listener l) {
    listeners.remove(l);
  }

  private synchronized void ensureLoop() {
    if (running) return;
    running = true;
    Thread t = new Thread(this::loop, "sse-client-loop");
    t.setDaemon(true);
    t.start();
  }

  private void loop() {
    while (running) {
      try {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .header("Accept", "text/event-stream")
            .timeout(Duration.ofSeconds(30)).GET().build();

        HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
          sleep(1500);
          continue;
        }

        try (var is = resp.body();
             var br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
          String line;
          String event = "message";
          StringBuilder data = new StringBuilder();
          while ((line = br.readLine()) != null) {
            if (line.isEmpty()) { // Event abschließen
              if (!data.isEmpty()) {
                fire(event, data.toString());
                data.setLength(0);
                event = "message";
              }
              continue;
            }
            if (line.startsWith(":")) continue; // Kommentar
            if (line.startsWith("event:")) {
              event = line.substring("event:".length()).trim();
            } else if (line.startsWith("data:")) {
              if (!data.isEmpty()) data.append('\n');
              data.append(line.substring("data:".length()).trim());
            }
          }
        }
      } catch (Exception e) {
        sleep(1500);
      }
    }
  }

  private void fire(String type, String data) {
    for (Listener l : listeners) {
      try {
        l.onEvent(type, data);
      } catch (Exception ignored) {
      }
    }
  }

  public interface Listener {
    void onEvent(String type, String data);
  }
}