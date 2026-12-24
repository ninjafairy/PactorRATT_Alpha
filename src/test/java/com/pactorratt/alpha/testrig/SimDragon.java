package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * A simulated P4dragon, to try its driver without one. It proves nothing about a real one: nobody has seen how that
 * answers.
 *
 * <p>It is a {@link SimPtc2} inside, because a P4dragon in its PTC-II compatibility mode says that it is one. Between
 * it and the driver, this changes what the P4dragon's manual says is different: the model in {@code VERSION}, that
 * {@code MYLEVEL 3} becomes a 4 in a compatibility mode, the FEC modes of Pactor-4, and that the modem forgets what
 * isn't saved when it is switched off. The rest are guesses that a test can switch on, to see that the driver copes.
 */
final class SimDragon extends TestLink {

    /** What the manual leaves open, or what an older or newer firmware may do. */
    enum Quirk {
        /** {@code VERSION ##} is a mistake. */
        NO_OWN_VERSION,
        /** Its highest level goes from 3 to 4 when it goes back into a compatibility mode. */
        LEVEL_GOES_UP,
        /** In a compatibility mode it shows a 4 as the highest level as a 3. */
        FOUR_SHOWN_AS_THREE,
        /** It leaves Hostmode without an answer. */
        SILENT_EXIT,
        /** {@code #DD} does nothing. */
        DEAF_TO_DD,
        /** The channel for Pactor has a callsign of its own in Hostmode. */
        CALLSIGN_OF_ITS_OWN,
        /** The Pactor channel doesn't answer {@code %T}. */
        NO_BYTE_COUNT
    }

    private static final int PACTOR = 31;
    private static final int LOG = 248;
    /** The highest mode the modem inside knows. */
    private static final int PACTOR_3 = 41;

    final SimPtc2 inside;
    private final Set<Quirk> quirks = new HashSet<>();
    private final Set<String> gone = new HashSet<>();

    /** Every line typed at the prompt. */
    final List<String> typed = new CopyOnWriteArrayList<>();
    /** Every command in Hostmode, except polls, and {@code text N} for text. A repeated packet counts once. */
    final List<String> commands = new CopyOnWriteArrayList<>();
    /** Lines of the modem's own log. Each comes instead of the list of channels, as another program's author found. */
    final List<String> logLines = new CopyOnWriteArrayList<>();

    /** Told of each line that is typed, before the modem gets it. */
    Consumer<String> atEachLine = line -> {
    };

    private String letter = "H";
    /** What it has again after it was switched off. */
    private Map<String, String> kept;
    private final StringBuilder line = new StringBuilder();
    private byte[] mine = new byte[0];
    private int lastCounter = -1;
    private String hostCall = "SCSPTC";

    SimDragon(SimAir air) {
        inside = new SimPtc2(air).simpleTerminal()
                .shows("PTCCOMP", "\r*** PTC-II COMPATIBILITY MODE: 1\r")
                .shows("ANOTCH", "\r*** PACTOR-4 AUTONOTCH: 1\r")
                .shows("CONINTEGRITY", "\r*** ROBUST CONNECT INTEGRITY: 0\r")
                .shows("NUL", "\r*** AMTOR UPPERCASE PARAMETER: 1\r")
                .lacks("NULL")
                .shows("PMONITOR STOP", "\rPACTOR Monitor stopped!\r=======================\r")
                .shows("SAP", "\r*** PARAMETERS SAVED\r");
        inside.set("LFIGNORE", "1");
        inside.set("MYLEVEL", "4");
        inside.set("TONES", "4");
        inside.set("CWID", "1  0");
        model("H");
        kept = inside.settings();
    }

    /** Switched off and on again: it has what it was told to keep. Another object, because the one inside can't be. */
    SimDragon switchedOffAndOn(SimAir air) {
        SimDragon again = new SimDragon(air).model(letter);
        again.quirks.addAll(quirks);
        kept.forEach(again::set);
        again.kept = kept;
        return again;
    }

    // ---- set up by a test

    SimDragon with(Quirk... quirks) {
        this.quirks.addAll(List.of(quirks));
        if (has(Quirk.NO_OWN_VERSION)) {
            inside.lacks("VERSION ##");
        }
        return this;
    }

    /** @param letter as the first property of its version has it */
    SimDragon model(String letter) {
        this.letter = letter;
        if (!has(Quirk.NO_OWN_VERSION)) {
            inside.shows("VERSION ##", "#0:" + letter + "#1:2.40.00  #2:1.20#3:N#4:5A0A#5:N\r");
        }
        return this;
    }

    /** One that isn't a P4dragon. */
    SimDragon otherModem(String letter) {
        with(Quirk.NO_OWN_VERSION).model(letter);
        inside.lacks("PTCCOMP").lacks("ANOTCH").lacks("CONINTEGRITY");
        return this;
    }

    /** Commands it doesn't have. The one inside still has them, because it needs some. */
    SimDragon lacks(List<String> commands) {
        gone.addAll(commands);
        return this;
    }

    private boolean has(Quirk quirk) {
        return quirks.contains(quirk);
    }

    void set(String setting, String value) {
        inside.set(setting, value);
    }

    /** As if its owner had typed SAP. */
    void keepsWhatItHas() {
        kept = inside.settings();
    }

    String get(String setting) {
        return inside.get(setting);
    }

    Map<String, String> settings() {
        return inside.settings();
    }

    private boolean isCompatible() {
        return inside.get("PTCCOMP") != null && !inside.get("PTCCOMP").equals("0");
    }

    // ---- at the prompt

    private void typedLine(String command) throws IOException {
        typed.add(command);
        atEachLine.accept(command);
        if (gone.contains(command) || gone.contains(command.split(" ")[0])) {
            // Which the one inside doesn't have either.
            passOn("NULL");
            return;
        }
        switch (command) {
            case "VERSION #" -> inside.model("2".equals(inside.get("PTCCOMP")) ? "A" : letter);
            case "PTCCOMP 1", "PTCCOMP 2" -> {
                if (has(Quirk.LEVEL_GOES_UP) && inside.get("MYLEVEL").equals("3")) {
                    inside.set("MYLEVEL", "4");
                }
            }
            case "SAP" -> kept = inside.settings();
            default -> {
            }
        }
        String taken = command.equals("MYLEVEL 3") && isCompatible() ? "MYLEVEL 4" : command;
        boolean showsFour = taken.equals("MYLEVEL 4") || taken.equals("MYLEVEL") && inside.get("MYLEVEL").equals("4");
        if (showsFour && isCompatible() && has(Quirk.FOUR_SHOWN_AS_THREE)) {
            // The one inside shows what it has, so it has a 3 while it answers.
            inside.set("MYLEVEL", "3");
            passOn("MYLEVEL");
            inside.set("MYLEVEL", "4");
        } else {
            passOn(taken);
        }
    }

    private void passOn(String command) throws IOException {
        inside.write((command + "\r").getBytes(StandardCharsets.ISO_8859_1));
    }

    // ---- in Hostmode

    private void packet(byte[] data) throws IOException {
        byte[] body = unstuffed(data);
        int channel = body[0] & 0xFF;
        boolean isCommand = (body[1] & 1) != 0;
        String text = new String(body, 3, body.length - 5, StandardCharsets.US_ASCII);
        int counter = body[1] & 0x80;
        boolean isNew = counter != lastCounter || (body[1] & 0x40) != 0;
        lastCounter = counter;
        boolean isPoll = channel > PACTOR || text.equals("G") || text.equals("%T");
        if (isNew && !isPoll) {
            commands.add(isCommand ? text : "text " + (body.length - 5));
        }
        String passedOn = text;
        byte[] answer = null;
        if (text.equals("#DD") && has(Quirk.DEAF_TO_DD)) {
            passedOn = "#NOTHING";
        } else if (text.matches("#U \\d+") && Integer.parseInt(text.substring(3)) > PACTOR_3) {
            passedOn = "#U 1";
        } else if (text.equals("JHOST0") && has(Quirk.SILENT_EXIT)) {
            answer = new byte[0];
        } else if (channel == 255 && !logLines.isEmpty()) {
            answer = reply(LOG, 7, ("\1\2\3\4" + logLines.getFirst() + "\n").getBytes(StandardCharsets.ISO_8859_1));
            logLines.removeFirst();
        } else if (text.equals("%T") && has(Quirk.NO_BYTE_COUNT)) {
            answer = reply(channel, 0, new byte[0]);
        } else if (text.startsWith("I") && has(Quirk.CALLSIGN_OF_ITS_OWN)) {
            hostCall = text.length() > 1 ? text.substring(2) : hostCall;
            answer = text.length() > 1 ? reply(channel, 0, new byte[0])
                    : reply(channel, 1, hostCall.getBytes(StandardCharsets.US_ASCII));
        }
        inside.write(isCommand && !passedOn.equals(text) ? toModem(channel, body[1], passedOn) : data);
        if (answer != null) {
            // It has to have seen the packet, or it would take the next one for a repeat. Its own answer is dropped.
            byte[] dropped = new byte[64];
            for (int n = inside.read(dropped); n > 0; n = inside.read(dropped)) {
                Arrays.fill(dropped, (byte) 0);
            }
            mine = answer;
        }
    }

    private static byte[] unstuffed(byte[] data) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int i = 2; i < data.length; i++) {
            body.write(data[i]);
            if (data[i] == (byte) 0xAA) {
                i++;
            }
        }
        return body.toByteArray();
    }

    private static byte[] toModem(int channel, int code, String command) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(channel);
        body.write(code);
        body.write(command.length() - 1);
        body.writeBytes(command.getBytes(StandardCharsets.US_ASCII));
        return packed(body.toByteArray());
    }

    private static byte[] reply(int channel, int code, byte[] data) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(channel);
        body.write(code);
        if (code >= 6) {
            body.write(data.length - 1);
        }
        body.writeBytes(data);
        if (code >= 1 && code <= 5) {
            body.write(0);
        }
        return packed(body.toByteArray());
    }

    /** With the header, the CRC and the extra zeros. */
    private static byte[] packed(byte[] body) {
        int crc = 0xFFFF;
        for (byte b : body) {
            crc ^= b & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 1) == 1 ? crc >> 1 ^ 0x8408 : crc >> 1;
            }
        }
        byte[] whole = Arrays.copyOf(body, body.length + 2);
        whole[body.length] = (byte) ~crc;
        whole[body.length + 1] = (byte) (~crc >> 8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xAA);
        out.write(0xAA);
        for (byte b : whole) {
            out.write(b);
            if (b == (byte) 0xAA) {
                out.write(0);
            }
        }
        return out.toByteArray();
    }

    // ---- the serial side

    @Override
    public void open(PortSettings where) throws IOException {
        mine = new byte[0];
        line.setLength(0);
        inside.open(where);
    }

    @Override
    public void close() {
        inside.close();
    }

    @Override
    public boolean isOpen() {
        return inside.isOpen();
    }

    @Override
    public String portName() {
        return inside.portName();
    }

    /** The driver writes each packet, and each line at the prompt, in one piece. */
    @Override
    public void write(byte[] data) throws IOException {
        if (!isOpen()) {
            throw new IOException("Not open");
        }
        tell(true, data, data.length);
        if (inside.isInHostmode()) {
            if (data.length > 2 && data[0] == (byte) 0xAA && data[1] == (byte) 0xAA) {
                packet(data);
            } else {
                inside.write(data);
            }
            return;
        }
        for (byte b : data) {
            if (b == '\r') {
                String typedLine = line.toString();
                line.setLength(0);
                typedLine(typedLine);
            } else if (line.isEmpty() && b == 0x1E) {
                inside.write(new byte[] {b});
            } else {
                line.append((char) (b & 0xFF));
            }
        }
    }

    @Override
    public int read(byte[] buf) {
        int n;
        if (mine.length > 0) {
            n = Math.min(buf.length, mine.length);
            System.arraycopy(mine, 0, buf, 0, n);
            mine = Arrays.copyOfRange(mine, n, mine.length);
        } else {
            n = inside.read(buf);
        }
        tell(false, buf, n);
        return n;
    }
}
