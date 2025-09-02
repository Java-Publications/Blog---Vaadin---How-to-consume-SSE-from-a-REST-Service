package com.svenruppert.rest;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.svenruppert.rest.handler.DataHandler;
import com.svenruppert.rest.handler.SseHandler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Minimal Core-Java REST/SSE Server (ohne externe Libraries).
 * \n
 * Features:
 * - /sse   : text/event-stream, sendet "update"-Events bei neuen Daten + Ping-Kommentare
 * - /data  : text/plain; Query-Parameter: since=<seq>|lastN=<n> (genau einer oder keiner)
 * - Wenn weder since noch lastN gesetzt ist, wird DEFAULT_LAST_N verwendet
 * - /health: einfacher Liveness-Check "OK"
 * - CLI    : In-Process-CLI liest Zeilen von stdin; jede Zeile wird als Datensatz gespeichert
 * und triggert ein SSE-Update (data: <highestSeq>)
 * <p>
 * Hinweis:
 * - Für die Demo sind CORS-Header permissiv gesetzt (Access-Control-Allow-Origin: *).
 * - Persistenz, Auth, TLS sind out-of-scope.
 */
public class RestServer {

  public static final int DEFAULT_LAST_N = 20;
  public static final String PATH_SSE = "/sse";
  public static final String PATH_DATA = "/data";
  public static final String PATH_HEALTH = "/health";
  public static final String CONTENT_TYPE = "text/plain; charset=utf-8";
  public static final int PORT = 8090;
  public static final long PING_INTERVAL_MILLIS = 30_000L;
  protected static final String ACCESS_CONTROL_ALLOW_ORIGIN = "Access-Control-Allow-Origin";

  private final HttpServer http;
  private final Set<OutputStream> sseClients = ConcurrentHashMap.newKeySet();
  private final CopyOnWriteArrayList<Entry> store = new CopyOnWriteArrayList<>();
  private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
  private final ExecutorService connectionExecutor = Executors.newCachedThreadPool();
  private final AtomicLong seq = new AtomicLong(0);

  public RestServer(int port)
      throws IOException {
    http = HttpServer.create(new InetSocketAddress(port), 0);
    http.createContext(PATH_SSE, new SseHandler(this));
    http.createContext(PATH_DATA, new DataHandler(this));
    http.createContext(PATH_HEALTH, ex -> respond(ex, 200, "OK"));
    http.setExecutor(connectionExecutor);
  }

  // --- Main ---
  public static void main(String[] args)
      throws Exception {
    RestServer srv = new RestServer(PORT);
    Runtime.getRuntime().addShutdownHook(new Thread(srv::stop));
    srv.start();
  }

  public AtomicLong getSeq() {
    return seq;
  }

  public Set<OutputStream> getSseClients() {
    return sseClients;
  }

  public ScheduledExecutorService getScheduler() {
    return scheduler;
  }

  public ExecutorService getConnectionExecutor() {
    return connectionExecutor;
  }

  public void writeEvent(OutputStream os, String event, String data)
      throws IOException {
    os.write(sseFormat(event, data));
    os.flush();
  }

  public void writeComment(OutputStream os, String comment)
      throws IOException {
    os.write(("# " + comment + "\n\n").getBytes(StandardCharsets.UTF_8));
    os.flush();
  }

  public byte[] sseFormat(String event, String data) {
    String msg = "event: " + event + "\n" + "data: " + data + "\n\n";
    return msg.getBytes(StandardCharsets.UTF_8);
  }

  // --- Utils ---
  public void addCors(HttpExchange ex) {
    ex.getResponseHeaders().add(ACCESS_CONTROL_ALLOW_ORIGIN, "*");
  }

  public void respond(HttpExchange ex, int code, String body)
      throws IOException {
    respond(ex, code, body, CONTENT_TYPE);
  }

  public void respond(HttpExchange ex, int code, String body, String contentType)
      throws IOException {
    Headers h = ex.getResponseHeaders();
    h.add("Content-Type", contentType);
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    ex.sendResponseHeaders(code, bytes.length);
    try (OutputStream os = ex.getResponseBody()) {
      os.write(bytes);
    }
  }

  public Map<String, List<String>> parseQuery(URI uri) {
    Map<String, List<String>> map = new LinkedHashMap<>();
    String query = uri.getRawQuery();
    if (query == null || query.isEmpty()) return map;
    for (String pair : query.split("&")) {
      int idx = pair.indexOf('=');
      String key = idx > 0 ? decode(pair.substring(0, idx)) : decode(pair);
      String val = idx > 0 && pair.length() > idx + 1 ? decode(pair.substring(idx + 1)) : "";
      map.computeIfAbsent(key, k -> new ArrayList<>()).add(val);
    }
    return map;
  }

  public String decode(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  public String first(List<String> list) {
    return (list == null || list.isEmpty()) ? null : list.get(0);
  }

  // --- Start / Stop ---
  public void start() {
    http.start();
    System.out.println("REST/SSE server running on http://localhost:" + PORT);
    // CLI-Thread für In-Process-Eingaben
    Thread cli = new Thread(this::cliLoop, "cli-loop");
    cli.setDaemon(true);
    cli.start();
  }

  public void stop() {
    try {
      http.stop(0);
    } catch (Exception ignored) {
    }
    try {
      scheduler.shutdownNow();
    } catch (Exception ignored) {
    }
    try {
      connectionExecutor.shutdownNow();
    } catch (Exception ignored) {
    }
    for (OutputStream os : sseClients) {
      try {
        os.close();
      } catch (IOException ignored) {
      }
    }
    sseClients.clear();
  }

  // --- CLI ---
  protected void cliLoop() {
    System.out.println("CLI bereit. Tippe Textzeilen ein. 'exit' beendet den Server.");
    try (BufferedReader br = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = br.readLine()) != null) {
        if (line.equalsIgnoreCase("exit")) {
          System.out.println("Beende Server…");
          stop();
          break;
        }
        if (line.isBlank()) {
          System.out.println("(leere Zeile ignoriert)");
          continue;
        }
        appendNew(line);
      }
    } catch (IOException e) {
      System.err.println("CLI beendet: " + e.getMessage());
    }
  }

  private void appendNew(String text) {
    long n = seq.incrementAndGet();
    Entry e = new Entry(n, Instant.now(), text);
    store.add(e);
    System.out.println("[APPEND] " + e);
    broadcastUpdate(n);
  }

  private void broadcastUpdate(long highestSeq) {
    String payload = Long.toString(highestSeq);
    byte[] bytes = sseFormat("update", payload);
    List<OutputStream> dead = new ArrayList<>();
    for (OutputStream os : sseClients) {
      try {
        os.write(bytes);
        os.flush();
      } catch (IOException e) {
        dead.add(os);
      }
    }
    if (!dead.isEmpty()) sseClients.removeAll(dead);
  }

  public List<Entry> since(long s) {
    List<Entry> out = new ArrayList<>();
    for (Entry e : store) if (e.seq() > s) out.add(e);
    return out;
  }

  public List<Entry> lastN(int n) {
    int size = store.size();
    if (n <= 0) return List.of();
    int from = Math.max(0, size - n);
    return new ArrayList<>(store.subList(from, size));
  }

}