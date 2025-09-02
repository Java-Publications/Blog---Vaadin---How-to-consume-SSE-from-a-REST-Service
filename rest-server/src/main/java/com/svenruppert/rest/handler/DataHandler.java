package com.svenruppert.rest.handler;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.svenruppert.rest.Entry;
import com.svenruppert.rest.RestServer;

import java.io.IOException;
import java.util.List;
import java.util.Map;

// --- DATA ---
public record DataHandler(RestServer restServer)
    implements HttpHandler {

  @Override
  public void handle(HttpExchange ex)
      throws IOException {
    if (!"GET".equals(ex.getRequestMethod())) {
      restServer.respond(ex, 405, "Method Not Allowed");
      return;
    }
    restServer.addCors(ex);

    Map<String, List<String>> q = restServer.parseQuery(ex.getRequestURI());
    String sinceStr = restServer.first(q.get("since"));
    String lastNStr = restServer.first(q.get("lastN"));

    List<Entry> result;
    if (sinceStr != null && !sinceStr.isBlank()) {
      long s;
      try {
        s = Long.parseLong(sinceStr);
      } catch (NumberFormatException nfe) {
        restServer.respond(ex, 400, "since must be a number");
        return;
      }
      result = restServer.since(s);
    } else {
      int n = RestServer.DEFAULT_LAST_N;
      if (lastNStr != null && !lastNStr.isBlank()) {
        try {
          n = Integer.parseInt(lastNStr);
        } catch (NumberFormatException nfe) {
          restServer.respond(ex, 400, "lastN must be a number");
          return;
        }
      }
      result = restServer.lastN(n);
    }

    // Ausgabe als text/plain, eine Zeile pro Eintrag: seq|ISO-TS|text
    StringBuilder sb = new StringBuilder();
    for (Entry e : result) {
      sb.append(e.toString()).append('\n');
    }
    restServer.respond(ex, 200, sb.toString(), RestServer.CONTENT_TYPE);
  }
}