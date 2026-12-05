package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.ACCENT;
import static dev.watchvoice.ui.UiViews.CARD;
import static dev.watchvoice.ui.UiViews.INK;
import static dev.watchvoice.ui.UiViews.MUTED;
import static dev.watchvoice.ui.UiViews.TEXT;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.groq.SpeechEngine;
import dev.watchvoice.storage.ShoppingStore;

import org.json.JSONArray;
import org.json.JSONObject;

final class ShoppingPanel {
    private final Activity activity;
    private final UiViews views;
    private final LinearLayout content;
    private final LinearLayout shopping;
    private final TextView heard;
    private final TextView actionStatus;
    private final Button clearChecked;
    private String shoppingSignature = "";

    ShoppingPanel(Activity activity, UiViews views) {
        this.activity = activity;
        this.views = views;
        content = views.column();

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        content.addView(scroll);
        LinearLayout shoppingContent = views.column();
        views.pad(shoppingContent, 20, 8, 20, 24);
        scroll.addView(shoppingContent);
        shoppingContent.addView(views.title("Shopping list", 24));
        views.gap(shoppingContent, 8);
        TextView tip =
                views.label(
                        "Hold the watch voice button and say “Shopping, add oat milk and bananas.”",
                        14,
                        MUTED);
        tip.setBackground(views.shape(CARD, 18));
        views.pad(tip, 14, 12, 14, 12);
        shoppingContent.addView(tip);
        views.gap(shoppingContent, 8);
        heard = views.label("", 14, MUTED);
        shoppingContent.addView(heard);
        actionStatus = views.label("", 14, ACCENT);
        shoppingContent.addView(actionStatus);
        views.gap(shoppingContent, 8);
        LinearLayout addRow = views.row();
        views.grow(addRow, views.action("+ Add item", INK, ACCENT, () -> editItem(null, null)));
        clearChecked =
                views.action(
                        "Clear checked",
                        ACCENT,
                        0,
                        () -> {
                            try {
                                ShoppingStore.clearChecked(activity);
                                refresh();
                            } catch (Exception e) {
                                toast(e);
                            }
                        });
        addRow.addView(clearChecked);
        shoppingContent.addView(addRow);
        views.gap(shoppingContent, 10);
        shopping = views.column();
        shoppingContent.addView(shopping);
    }

    View view() {
        return content;
    }

    void refresh() {
        String transcript = SpeechEngine.lastTranscript;
        heard.setText(activity.getString(R.string.heard_transcript, transcript));
        heard.setVisibility(transcript.isEmpty() ? View.GONE : View.VISIBLE);
        actionStatus.setText(SpeechEngine.lastAction);
        updateItems();
    }

    private void updateItems() {
        try {
            JSONArray items = ShoppingStore.items(activity);
            String current = items.toString();
            if (current.equals(shoppingSignature) && shopping.getChildCount() > 0) return;
            shoppingSignature = current;
            shopping.removeAllViews();
            boolean checkedExists = false;
            if (items.length() == 0) {
                TextView empty = views.label("Your shopping list is empty.", 15, MUTED);
                views.pad(empty, 8, 18, 8, 18);
                shopping.addView(empty);
            }
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String id = item.getString("id"), name = item.getString("text");
                boolean checked = item.optBoolean("checked");
                checkedExists |= checked;
                LinearLayout entry = views.row();
                entry.setBackground(views.shape(CARD, 16));
                views.pad(entry, 10, 3, 7, 3);
                CheckBox box = new CheckBox(activity);
                box.setText(name);
                box.setTextSize(16);
                box.setTextColor(TEXT);
                box.setChecked(checked);
                box.setMinHeight(views.dp(48));
                box.setButtonTintList(ColorStateList.valueOf(ACCENT));
                box.setOnCheckedChangeListener(
                        (b, on) -> {
                            try {
                                ShoppingStore.check(activity, id, on);
                                refresh();
                            } catch (Exception e) {
                                toast(e);
                            }
                        });
                views.grow(entry, box);
                entry.addView(views.action("Edit", ACCENT, 0, () -> editItem(id, name)));
                shopping.addView(entry);
                views.gap(shopping, 6);
            }
            clearChecked.setEnabled(checkedExists);
            clearChecked.setAlpha(checkedExists ? 1f : .45f);
        } catch (Exception e) {
            actionStatus.setText(R.string.shopping_load_error);
        }
    }

    private void editItem(String id, String initial) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint("Shopping item");
        if (initial != null) {
            input.setText(initial);
            input.setSelection(initial.length());
        }
        LinearLayout holder = views.column();
        views.pad(holder, 22, 6, 22, 0);
        holder.addView(input);
        AlertDialog dialog =
                new AlertDialog.Builder(activity)
                        .setTitle(id == null ? "Add shopping item" : "Edit shopping item")
                        .setView(holder)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Save", null)
                        .create();
        dialog.setOnShowListener(
                x -> {
                    input.requestFocus();
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                            .setOnClickListener(
                                    v -> {
                                        String value = input.getText().toString().trim();
                                        if (value.isEmpty() || value.length() > 200) {
                                            input.setError("Enter 1 to 200 characters");
                                            return;
                                        }
                                        try {
                                            if (id == null) ShoppingStore.add(activity, value, "");
                                            else ShoppingStore.edit(activity, id, value);
                                            refresh();
                                            dialog.dismiss();
                                        } catch (Exception e) {
                                            toast(e);
                                        }
                                    });
                });
        if (dialog.getWindow() != null)
            dialog.getWindow()
                    .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    private void toast(Exception e) {
        Toast.makeText(
                        activity,
                        e.getMessage() == null ? "Something went wrong" : e.getMessage(),
                        Toast.LENGTH_SHORT)
                .show();
    }
}
