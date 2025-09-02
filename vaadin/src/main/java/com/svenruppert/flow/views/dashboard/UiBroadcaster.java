package com.svenruppert.flow.views.dashboard;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// --- Einfacher Broadcaster, um UI-Updates threadsicher zu verteilen ---
public final class UiBroadcaster {
  private UiBroadcaster() {
  }

  private static final List<UI> UI_LIST = new CopyOnWriteArrayList<>();

  public static void register(UI ui) {
    UI_LIST.add(ui);
  }

  public static void unregister(UI ui) {
    UI_LIST.remove(ui);
  }

  public static void broadcast(Command task) {
    for (UI ui : List.copyOf(UI_LIST)) {
      try {
        ui.access(task);
      } catch (Exception ignored) {
      }
    }
  }
}