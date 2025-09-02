package com.svenruppert.flow.views.dashboard;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.flow.MainLayout;
import com.vaadin.flow.component.Composite;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.Route;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Vaadin-Flow-Demo: Serverseitiger SSE-Client + REST-Nachladen (ohne JavaScript).
 * - SSE signalisiert neue Daten (event: update, data: <seq>)
 * - REST /data liefert Nutzdaten (since=<seq> oder lastN=<n>)
 */
@Route(value = DashboardView.ROUTE, layout = MainLayout.class)
public class DashboardView
    extends Composite<VerticalLayout>
    implements HasLogger {

  public static final String ROUTE = "dashboard";

  // --- Konfiguration ---
  private static final String BASE = "http://localhost:8090"; // Server-Basis
  private static final String SSE_URL = BASE + "/sse";
  private static final String DATA_URL = BASE + "/data";
  private static final int DEFAULT_LAST_N = 20;

  // --- UI ---
  private final Grid<Entry> grid = new Grid<>(Entry.class, false);
  private final Button fetchBtn = new Button("Daten holen");
  private final Span status = new Span("Wartend auf Ereignisse …");

  // --- Client-Services ---
  private final DataClient dataClient = new DataClient(DATA_URL);
  private final SseClientService sseClient = new SseClientService(SSE_URL);
  private final AtomicBoolean hasNew = new AtomicBoolean(false);
  // --- Zustand ---
  private volatile Long lastSeq = null; // letzte bestätigte Sequenz

  public DashboardView() {
    getContent().setSizeFull();

    grid.addColumn(Entry::seq).setHeader("Seq").setAutoWidth(true).setFlexGrow(0);
    grid.addColumn(e -> e.ts().toString()).setHeader("Zeitstempel").setAutoWidth(true).setFlexGrow(0);
    grid.addColumn(Entry::text).setHeader("Text").setFlexGrow(1);

    fetchBtn.setEnabled(false);
    fetchBtn.addClickListener(e -> fetch());

    getContent().add(status, fetchBtn, grid);

    addAttachListener(ev -> {
      UI ui = ev.getUI();
      UiBroadcaster.register(ui);

      SseClientService.Listener l = (type, data) -> {
        if ("update".equals(type)) {
          try {
            long seq = Long.parseLong(data.trim());
            // nur markieren; Fetch entscheidet über Delta/lastN
            hasNew.set(true);
            UiBroadcaster.broadcast(() -> {
              fetchBtn.setEnabled(true);
              status.setText("Neue Daten verfügbar (seq=" + seq + ") – bitte abrufen.");
              Notification.show("Neue Daten verfügbar", 1200, Notification.Position.TOP_CENTER);
            });
          } catch (NumberFormatException ignore) {
            // Fallback: Hinweis ohne seq
            hasNew.set(true);
            UiBroadcaster.broadcast(() -> {
              fetchBtn.setEnabled(true);
              status.setText("Neue Daten verfügbar – bitte abrufen.");
            });
          }
        }
      };

      sseClient.addListener(l);

      addDetachListener(ev2 -> {
        sseClient.removeListener(l);
        UiBroadcaster.unregister(ui);
      });
    });
  }

  private void fetch() {
    fetchBtn.setEnabled(false);
    List<Entry> toShow;
    if (lastSeq != null) {
      toShow = dataClient.fetchSince(lastSeq);
    } else {
      toShow = dataClient.fetchLastN(DEFAULT_LAST_N);
    }

    if (!toShow.isEmpty()) {
      lastSeq = toShow.getLast().seq(); // neueste merken
    }

    UI ui = UI.getCurrent();
    if (ui != null) {
      // effectively final
      ui.access(() -> {
        if (!toShow.isEmpty()) {
          List<Entry> current = new ArrayList<>(grid.getListDataView().getItems().toList());
          current.addAll(toShow);
          grid.setItems(current);
          status.setText("Daten geladen (" + current.size() + " Einträge).");
        } else {
          status.setText("Keine neuen Einträge.");
        }
        hasNew.set(false);
      });
    }
  }
}