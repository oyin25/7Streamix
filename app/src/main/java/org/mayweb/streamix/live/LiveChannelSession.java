package org.mayweb.streamix.live;

import java.util.ArrayList;
import java.util.List;

/**
 * Hands the current channel / live-event list from the Sport page to the
 * player, so the in-player channel panel can switch channels without
 * closing the player. Kept in memory only; if the process is recreated the
 * panel simply stays hidden.
 */
public final class LiveChannelSession {

    private static final ArrayList<SportEvent> EVENTS = new ArrayList<SportEvent>();

    private LiveChannelSession() {
    }

    public static synchronized void set(List<SportEvent> events) {
        if (events == null) return;
        EVENTS.clear();
        EVENTS.addAll(events);
    }

    public static synchronized ArrayList<SportEvent> get() {
        return new ArrayList<SportEvent>(EVENTS);
    }

    public static synchronized int size() {
        return EVENTS.size();
    }

    public static synchronized SportEvent find(String key) {
        if (key == null || key.isEmpty()) return null;
        for (SportEvent event : EVENTS) {
            if (key.equals(event.key)) return event;
        }
        return null;
    }
}
