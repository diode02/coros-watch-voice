package dev.watchvoice.reminders;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** App-private reminder records; the UUID is also the identity of the Android alarm. */
final class ReminderStore {
    private static final String KEY = "entries";
    private static final int CAPACITY = 100;
    private static final int HISTORY_LIMIT = 25;

    record Entry(String id, String text, String source, long dueAt, Status status) {}

    enum Status {
        PENDING,
        DELIVERED,
        NOTIFICATIONS_OFF
    }

    private ReminderStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("voice_reminders", Context.MODE_PRIVATE);
    }

    static synchronized List<Entry> all(Context context) throws JSONException {
        JSONArray array = new JSONArray(prefs(context).getString(KEY, "[]"));
        List<Entry> entries = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            entries.add(
                    new Entry(
                            row.getString("id"),
                            row.getString("text"),
                            row.optString("source"),
                            row.getLong("dueAt"),
                            Status.valueOf(row.getString("status"))));
        }
        entries.sort(Comparator.comparingLong(Entry::dueAt));
        return entries;
    }

    static synchronized Entry pending(Context context, String id) throws JSONException {
        for (Entry entry : all(context))
            if (entry.id().equals(id) && entry.status() == Status.PENDING) return entry;
        return null;
    }

    static synchronized Entry add(Context context, String text, String source, long dueAt)
            throws JSONException {
        List<Entry> entries = all(context);
        if (!source.isEmpty())
            for (Entry entry : entries) if (source.equals(entry.source())) return null;
        if (entries.stream().filter(e -> e.status() == Status.PENDING).count() >= CAPACITY)
            throw new IllegalStateException("Too many pending reminders");
        Entry entry = new Entry(UUID.randomUUID().toString(), text, source, dueAt, Status.PENDING);
        entries.add(entry);
        save(context, entries);
        return entry;
    }

    static synchronized void remove(Context context, String id) throws JSONException {
        List<Entry> entries = all(context);
        if (entries.removeIf(e -> e.id().equals(id))) save(context, entries);
    }

    static synchronized void updateStatus(Context context, Entry current, Status status)
            throws JSONException {
        List<Entry> entries = all(context);
        for (int i = 0; i < entries.size(); i++)
            if (entries.get(i).id().equals(current.id())) {
                entries.set(
                        i,
                        new Entry(
                                current.id(),
                                current.text(),
                                current.source(),
                                current.dueAt(),
                                status));
                save(context, entries);
                return;
            }
    }

    private static void save(Context context, List<Entry> entries) throws JSONException {
        entries.sort(Comparator.comparingLong(Entry::dueAt).reversed());
        JSONArray array = new JSONArray();
        int history = 0;
        for (Entry e : entries) {
            if (e.status() != Status.PENDING && history++ >= HISTORY_LIMIT) continue;
            array.put(
                    new JSONObject()
                            .put("id", e.id())
                            .put("text", e.text())
                            .put("source", e.source())
                            .put("dueAt", e.dueAt())
                            .put("status", e.status().name()));
        }
        if (!prefs(context).edit().putString(KEY, array.toString()).commit())
            throw new IllegalStateException("Could not save reminders");
    }
}
