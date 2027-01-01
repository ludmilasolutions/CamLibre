package com.camlibre.app.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe connection state machine recording state transitions for diagnostics and UI.
 */
public class ConnectionStateMachine {

    public interface Listener {
        void onStateChanged(ConnectionState from, ConnectionState to, String reason);
    }

    private volatile ConnectionState currentState = ConnectionState.IDLE;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<String> history = new ArrayList<>();

    public void addListener(Listener l) {
        if (l != null) listeners.addIfAbsent(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public ConnectionState getState() {
        return currentState;
    }

    public synchronized void transition(ConnectionState next, String reason) {
        if (next == null) return;
        ConnectionState prev = this.currentState;
        if (prev == next && reason == null) return;
        this.currentState = next;
        if (history.size() >= 40) {
            history.remove(0);
        }
        history.add(prev.name() + "->" + next.name() + (reason != null && !reason.isEmpty() ? " (" + reason + ")" : ""));
        for (Listener l : listeners) {
            l.onStateChanged(prev, next, reason != null ? reason : next.label);
        }
    }

    public synchronized List<String> getHistory() {
        return new ArrayList<>(history);
    }
}
