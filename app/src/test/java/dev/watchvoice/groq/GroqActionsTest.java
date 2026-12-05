package dev.watchvoice.groq;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

public final class GroqActionsTest {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static String wrap(String content, String reason) throws Exception {
        return new JSONObject()
                .put(
                        "choices",
                        new JSONArray()
                                .put(
                                        new JSONObject()
                                                .put("finish_reason", reason)
                                                .put(
                                                        "message",
                                                        new JSONObject().put("content", content))))
                .toString();
    }

    private static void reject(String json, String reason) throws Exception {
        try {
            GroqActions.response(wrap(json, reason));
            throw new AssertionError("Unexpected action: " + json);
        } catch (JSONException expected) {
        }
    }

    @Test
    public void verifiesExpectedBehavior() throws Exception {
        String raw = "Shopping, add oat milk and 2 bananas.";
        JSONObject request = GroqActions.request(raw);
        check(request.getString("model").equals("openai/gpt-oss-20b"), "expected model");
        JSONArray messages = request.getJSONArray("messages");
        check(
                messages.getJSONObject(0).getString("content").contains("shopping.add"),
                "system action contract");
        check(
                new JSONObject(messages.getJSONObject(1).getString("content"))
                        .getString("transcript")
                        .equals(raw),
                "unmodified transcript as user data");
        JSONObject schema = request.getJSONObject("response_format").getJSONObject("json_schema");
        check(schema.getBoolean("strict"), "strict schema enabled");
        JSONArray variants =
                schema.getJSONObject("schema")
                        .getJSONObject("properties")
                        .getJSONObject("decision")
                        .getJSONArray("anyOf");
        check(variants.length() == 3, "only supported options");
        String add =
                "{\"decision\":{\"action\":\"shopping.add\",\"items\":[\" oat milk \",\"2"
                        + " bananas\",\"OAT MILK\"]}}";
        VoiceAction.Decision result = GroqActions.response(wrap(add, "stop"));
        check(
                result.action == VoiceAction.SHOPPING_ADD
                        && result.items.equals(Arrays.asList("oat milk", "2 bananas")),
                "multi-item mapping");
        check(
                GroqActions.response(wrap("{\"decision\":{\"action\":\"none\"}}", "stop")).action
                        == VoiceAction.NONE,
                "unsupported/ambiguous is no-op");
        reject(add, "length");
        reject(add + " extra", "stop");
        reject("{\"decision\":{\"action\":\"shopping.remove\",\"items\":[\"milk\"]}}", "stop");
        reject("{\"decision\":{\"action\":\"shopping.add\",\"items\":[1]}}", "stop");
        reject("{\"decision\":{\"action\":\"shopping.add\",\"items\":[\"\"]}}", "stop");
        reject("{\"decision\":{\"action\":\"shopping.add\",\"items\":[]}}", "stop");
        reject("{\"decision\":{\"action\":\"none\",\"items\":[\"milk\"]}}", "stop");
        reject(
                "{\"decision\":{\"action\":\"shopping.add\",\"items\":[\"milk\"],\"extra\":true}}",
                "stop");
    }

    @Test
    public void reminderRequiresOnlyExplicitValidRelativeArgs() throws Exception {
        JSONObject action =
                new JSONObject()
                        .put("action", "reminder.create")
                        .put("message", "  Stretch ")
                        .put("delaySeconds", 1200);
        VoiceAction.Decision decision =
                GroqActions.response(
                        wrap(new JSONObject().put("decision", action).toString(), "stop"));
        check(
                decision.action == VoiceAction.REMINDER_CREATE
                        && decision.delaySeconds == 1200
                        && "Stretch".equals(decision.reminderMessage)
                        && decision.items.isEmpty(),
                "valid reminder");
        for (Object delay :
                new Object[] {0, -1, 604801, "1200", 1.5, 604800000000L, JSONObject.NULL}) {
            action.put("delaySeconds", delay);
            reject(new JSONObject().put("decision", action).toString(), "stop");
        }
        action.put("delaySeconds", 1200);
        for (Object message : new Object[] {"", "\n", "x".repeat(201), JSONObject.NULL}) {
            action.put("message", message);
            reject(new JSONObject().put("decision", action).toString(), "stop");
        }
        action.put("message", "Stretch").put("extra", true);
        reject(new JSONObject().put("decision", action).toString(), "stop");
    }
}
