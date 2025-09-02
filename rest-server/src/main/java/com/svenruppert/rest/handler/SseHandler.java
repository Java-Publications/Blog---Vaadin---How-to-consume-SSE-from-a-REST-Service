package com.svenruppert.rest.handler;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.svenruppert.rest.RestServer;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

// --- SSE ---
public record SseHandler(RestServer restServer)
    implements HttpHandler {

  @Override
  public void handle(HttpExchange ex)
      throws IOException {
    if (!"GET".equals(ex.getRequestMethod())) {
      restServer.respond(ex, 405, "Method Not Allowed");
      return;
    }
    restServer.addCors(ex);
    Headers h = ex.getResponseHeaders();
    h.add("Content-Type", "text/event-stream; charset=utf-8");
    h.add("Cache-Control", "no-cache");
    h.add("Connection", "keep-alive");
    ex.sendResponseHeaders(200, 0);

    final OutputStream os = ex.getResponseBody();
    restServer.getSseClients().add(os);
    // Initiales Event
    restServer.writeEvent(os, "init", "ready");

    // Keep-Alive Pings
    ScheduledFuture<?> pinger = restServer.getScheduler().scheduleAtFixedRate(() -> {
      try {
        restServer.writeComment(os, "ping");
      } catch (IOException e) { /* will be closed below */ }
    }, RestServer.PING_INTERVAL_MILLIS, RestServer.PING_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);

    // Blockierend offen halten, bis Client/OS schließt
    restServer.getConnectionExecutor().execute(() -> {
      try (os) {
        // NOP: wir schreiben nur bei Events, sonst hält Ping die Leitung offen
        // Warten bis eine Ausnahme auftritt / OS geschlossen wird
        // (ein explizites Read/Write-Loop ist hier nicht nötig)
        Thread.currentThread().join();
      } catch (InterruptedException ignored) {
      } catch (Exception ignored) {
      } finally {
        pinger.cancel(true);
        restServer.getSseClients().remove(os);
        try {
          os.close();
        } catch (IOException ignored) {
        }
      }
    });
  }
}