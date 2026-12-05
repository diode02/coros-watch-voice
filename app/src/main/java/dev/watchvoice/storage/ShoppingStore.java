package dev.watchvoice.storage;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ShoppingStore {
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("shopping", Context.MODE_PRIVATE);
    }

    public static synchronized JSONArray items(Context c) {
        try {
            return new JSONArray(prefs(c).getString("items", "[]"));
        } catch (JSONException e) {
            throw new IllegalStateException("Could not read the shopping list", e);
        }
    }

    private static void save(Context c, JSONArray items) {
        if (!prefs(c).edit().putString("items", items.toString()).commit())
            throw new IllegalStateException("Could not save shopping list");
    }

    public static synchronized boolean add(Context c, String text, String source)
            throws JSONException {
        return !addAll(c, Collections.singletonList(text), source).isEmpty();
    }

    public static synchronized List<String> addAll(Context c, List<String> items, String source)
            throws JSONException {
        JSONArray array = items(c);
        Set<String> existing = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            if (!row.optBoolean("checked")
                    || (!source.isEmpty() && source.equals(row.optString("source"))))
                existing.add(row.getString("text").toLowerCase(Locale.ROOT));
        }
        Map<String, String> added = new LinkedHashMap<>();
        for (String text : items) {
            if (!existing.add(text.toLowerCase(Locale.ROOT))) continue;
            if (array.length() >= 1000)
                throw new IllegalStateException("Shopping list is full; clear checked items first");
            String id = UUID.randomUUID().toString();
            array.put(
                    new JSONObject()
                            .put("id", id)
                            .put("text", text)
                            .put("checked", false)
                            .put("source", source)
                            .put("created", System.currentTimeMillis()));
            added.put(id, text);
        }
        if (!added.isEmpty()) save(c, array);
        for (Map.Entry<String, String> entry : added.entrySet()) {
            Intent event =
                    new Intent("dev.watchvoice.SHOPPING_ITEM_ADDED")
                            .setPackage("net.dinglisch.android.taskerm")
                            .putExtra("item", entry.getValue())
                            .putExtra("item_id", entry.getKey())
                            .putExtra("source", "watch_voice");
            try {
                c.sendBroadcast(event);
            } catch (RuntimeException e) {
                android.util.Log.w("WatchVoice", "Shopping item saved; Tasker notification failed");
            }
        }
        return new ArrayList<>(added.values());
    }

    public static synchronized void check(Context c, String id, boolean checked)
            throws JSONException {
        JSONArray a = items(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject row = a.getJSONObject(i);
            if (id.equals(row.getString("id"))) row.put("checked", checked);
        }
        save(c, a);
    }

    public static synchronized void edit(Context c, String id, String text) throws JSONException {
        JSONArray a = items(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject row = a.getJSONObject(i);
            if (id.equals(row.getString("id"))) row.put("text", text);
        }
        save(c, a);
    }

    public static synchronized void clearChecked(Context c) throws JSONException {
        JSONArray keep = new JSONArray(), a = items(c);
        for (int i = 0; i < a.length(); i++)
            if (!a.getJSONObject(i).optBoolean("checked")) keep.put(a.getJSONObject(i));
        save(c, keep);
    }
}
