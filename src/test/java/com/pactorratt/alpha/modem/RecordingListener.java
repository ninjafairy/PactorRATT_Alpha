package com.pactorratt.alpha.modem;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps every event as a line of text. */
public final class RecordingListener implements ModemListener {

    public final List<String> events = new CopyOnWriteArrayList<>();
    public final List<LinkState> states = new CopyOnWriteArrayList<>();

    @Override
    public void textReceived(String text) {
        events.add("text " + text.replace("\r", "\\r").replace("\n", "\\n"));
    }

    @Override
    public void connectFrameHeard(String call, String line) {
        events.add("heard call to " + call);
    }

    @Override
    public void linkUp(String peer, boolean longPath) {
        events.add("up " + peer + (longPath ? " via LONGPATH" : ""));
    }

    @Override
    public void linkDown(String detail) {
        events.add("down " + detail);
    }

    @Override
    public void callFailed(String detail) {
        events.add("call failed");
    }

    @Override
    public void fecEnded() {
        events.add("fec ended");
    }

    @Override
    public void fecChanged() {
        events.add("other fec");
    }

    @Override
    public void stateChanged(LinkState news) {
        states.add(news);
        events.add("state");
    }

    @Override
    public void connectionLost(String message) {
        events.add("lost " + message);
    }

    /** The events that start with one of these words. */
    public List<String> only(String... words) {
        return events.stream().filter(e -> List.of(words).contains(e.split(" ", 2)[0])).toList();
    }
}
