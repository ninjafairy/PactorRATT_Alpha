package com.pactorratt.alpha.modem;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Answers a driver's questions in a test, and keeps what it said. */
public final class RecordingPrompts implements ModemPrompts {

    private final boolean answer;
    public final List<String> said = new CopyOnWriteArrayList<>();
    /** Run when a question is asked, before it is answered. */
    public Runnable onQuestion = () -> {
    };

    /** Run when a message is shown, before it is closed. */
    public Runnable onTell = () -> {
    };

    /** The text of each warning. */
    public final List<String> warnings = new CopyOnWriteArrayList<>();

    public RecordingPrompts(boolean answer) {
        this.answer = answer;
    }

    @Override
    public void tell(String title, String message) {
        said.add("tell " + title);
        onTell.run();
    }

    @Override
    public void warn(String title, String message) {
        said.add("warn " + title);
        warnings.add(message);
    }

    @Override
    public void notice(String title, String message, int seconds) {
        said.add("notice " + title);
    }

    @Override
    public boolean confirm(String title, String intro, String copyable, String question) {
        said.add("confirm " + title + ": " + copyable);
        onQuestion.run();
        return answer;
    }
}
