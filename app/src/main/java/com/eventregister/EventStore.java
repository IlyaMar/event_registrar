package com.eventregister;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class EventStore {
    static final String CSV_FILENAME = "events.csv";
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    // The UTF-8 signature lets spreadsheet apps recognize the CSV encoding automatically.
    private static final String UTF8_SIGNATURE = "\uFEFF";
    private static final byte[] BOM = UTF8_SIGNATURE.getBytes(StandardCharsets.UTF_8);
    private static final byte[] HEADER = (UTF8_SIGNATURE + "event_type,start_date_time,duration_ms\r\n")
            .getBytes(StandardCharsets.UTF_8);
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.ROOT);

    record Clock(long epoch, long elapsed, int boot) {
        static Clock now(Context context) {
            return new Clock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                    Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1));
        }
    }

    record Event(long epoch, long elapsed, int boot, String timestamp) {
        static Event start(Clock clock) {
            String timestamp = TIMESTAMP.format(Instant.ofEpochMilli(clock.epoch).atZone(ZoneId.systemDefault()));
            return new Event(clock.epoch, clock.elapsed, clock.boot, timestamp);
        }

        long duration(Clock now) {
            if (boot == now.boot && now.elapsed >= elapsed) {
                return now.elapsed - elapsed;
            }
            return Math.max(0, now.epoch - epoch);
        }
    }

    record State(List<String> types, String type, Event event) {}

    private final File stateFile;
    private final File csvFile;
    private final String defaultType;

    EventStore(Context context) {
        this(context.getFilesDir(), context.getString(R.string.default_type));
    }

    EventStore(File directory, String defaultType) {
        stateFile = new File(directory, "timer.json");
        csvFile = new File(directory, CSV_FILENAME);
        this.defaultType = defaultType;
    }

    // Reads and writes run on IO, which serializes actions from the app and all widget instances.
    State read() throws IOException, JSONException {
        if (!stateFile.exists()) {
            upgradeCsvEncoding();
            return new State(Collections.singletonList(defaultType), defaultType, null);
        }
        JSONObject data = new JSONObject(new String(Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8));
        if (data.has("pendingRow")) {
            completeRow(data.getLong("csvOffset"), data.getString("pendingRow"));
            data.remove("csvOffset");
            data.remove("pendingRow");
            save(data);
        }
        // Resolve old journal offsets before adding any bytes to the beginning of the CSV.
        upgradeCsvEncoding();

        List<String> types = new ArrayList<>();
        JSONArray names = data.getJSONArray("types");
        for (int index = 0; index < names.length(); index++) {
            types.add(names.getString(index));
        }
        JSONObject running = data.optJSONObject("event");
        Event event = running == null ? null : new Event(running.getLong("epoch"),
                running.getLong("elapsed"), running.getInt("boot"), running.getString("timestamp"));
        return new State(Collections.unmodifiableList(types), data.getString("type"), event);
    }

    void advance(Clock now) throws IOException, JSONException {
        State previous = read();
        State next = new State(previous.types, previous.type, Event.start(now));
        JSONObject data = encode(next);

        if (previous.event != null) {
            String row = quote(previous.type) + "," + previous.event.timestamp + ","
                    + previous.event.duration(now) + "\r\n";
            // Keep the next timer and the pending row together until the CSV is durable.
            data.put("csvOffset", csvFile.length());
            data.put("pendingRow", row);
            save(data);
            read();
        } else {
            save(data);
        }
    }

    void clear() throws IOException, JSONException {
        State state = read();
        if (state.event != null) {
            save(encode(new State(state.types, state.type, null)));
        }
    }

    void selectType(String type) throws IOException, JSONException {
        State state = read();
        if (state.types.contains(type) && !state.type.equals(type)) {
            save(encode(new State(state.types, type, state.event)));
        }
    }

    boolean addType(String type) throws IOException, JSONException {
        State state = read();
        if (state.types.stream().anyMatch(type::equalsIgnoreCase)) {
            return false;
        }
        List<String> types = new ArrayList<>(state.types);
        types.add(type);
        save(encode(new State(types, state.type, state.event)));
        return true;
    }

    void exportTo(OutputStream output) throws IOException, JSONException {
        read();
        if (csvFile.length() > 0) {
            Files.copy(csvFile.toPath(), output);
        } else {
            output.write(HEADER);
        }
    }

    private static JSONObject encode(State state) throws JSONException {
        JSONObject data = new JSONObject();
        data.put("types", new JSONArray(state.types));
        data.put("type", state.type);
        if (state.event != null) {
            JSONObject running = new JSONObject();
            running.put("epoch", state.event.epoch);
            running.put("elapsed", state.event.elapsed);
            running.put("boot", state.event.boot);
            running.put("timestamp", state.event.timestamp);
            data.put("event", running);
        }
        return data;
    }

    private void save(JSONObject data) throws IOException {
        File staging = new File(stateFile.getParentFile(), "timer.tmp");
        try (FileOutputStream stream = new FileOutputStream(staging)) {
            stream.write(data.toString().getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        }
        Files.move(staging.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    private void completeRow(long offset, String row) throws IOException {
        try (RandomAccessFile stream = new RandomAccessFile(csvFile, "rw")) {
            byte[] bytes = row.getBytes(StandardCharsets.UTF_8);
            long end = offset + (offset == 0 ? HEADER.length : 0) + bytes.length;
            if (stream.length() < offset || stream.length() > end) {
                throw new IOException("Unexpected event-log size");
            }
            // The existing prefix belongs to older events. Rewriting the pending tail is idempotent.
            stream.seek(offset);
            if (offset == 0) {
                stream.write(HEADER);
            }
            stream.write(bytes);
            stream.getFD().sync();
        }
    }

    private void upgradeCsvEncoding() throws IOException {
        if (csvFile.length() == 0 || hasUtf8Signature()) {
            return;
        }
        File staging = new File(csvFile.getParentFile(), "events.tmp");
        try (FileOutputStream stream = new FileOutputStream(staging)) {
            stream.write(BOM);
            Files.copy(csvFile.toPath(), stream);
            stream.getFD().sync();
        }
        Files.move(staging.toPath(), csvFile.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    private boolean hasUtf8Signature() throws IOException {
        try (BufferedInputStream stream = new BufferedInputStream(new FileInputStream(csvFile), BOM.length)) {
            for (byte expected : BOM) {
                if (stream.read() != Byte.toUnsignedInt(expected)) {
                    return false;
                }
            }
            return true;
        }
    }

    private static String quote(String field) {
        return "\"" + field.replace("\"", "\"\"") + "\"";
    }
}
