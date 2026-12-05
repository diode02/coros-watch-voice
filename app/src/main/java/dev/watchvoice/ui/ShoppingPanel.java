package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.ACCENT;
import static dev.watchvoice.ui.UiViews.CARD;
import static dev.watchvoice.ui.UiViews.INK;
import static dev.watchvoice.ui.UiViews.MUTED;
import static dev.watchvoice.ui.UiViews.SELECTED;
import static dev.watchvoice.ui.UiViews.TEXT;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Rect;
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
import dev.watchvoice.storage.RecordingFiles;
import dev.watchvoice.storage.RecordingLinks;
import dev.watchvoice.storage.ShoppingStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

final class ShoppingPanel {
    private record PlaybackButton(Button button, String source, String item) {}

    private final Activity activity;
    private final UiViews views;
    private final LinearLayout content;
    private final LinearLayout shopping;
    private final ScrollView scroll;
    private final TextView recordingContext;
    private final RecordingPlayer player;
    private final File recordingDirectory;
    private final List<PlaybackButton> playbackButtons = new ArrayList<>();
    private String focusedRecording;
    private boolean scrollToRecording;
    private final TextView heard;
    private final TextView actionStatus;
    private final Button clearChecked;
    private String shoppingSignature = "";

    ShoppingPanel(Activity activity, UiViews views) {
        this.activity = activity;
        this.views = views;
        content = views.column();

        recordingDirectory = RecordingFiles.directory(activity);
        player =
                new RecordingPlayer(
                        this::refreshPlaybackButtons,
                        () ->
                                Toast.makeText(
                                                activity,
                                                R.string.recording_play_failed,
                                                Toast.LENGTH_SHORT)
                                        .show());
        scroll = new ScrollView(activity);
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
        recordingContext = views.label("", 14, ACCENT);
        views.pad(recordingContext, 8, 4, 8, 10);
        recordingContext.setVisibility(View.GONE);
        shoppingContent.addView(recordingContext);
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

    void focusRecording(String source) {
        focusedRecording = source;
        scrollToRecording = source != null;
        shoppingSignature = "";
    }

    void releasePlayer() {
        player.stop();
    }

    private void refreshPlaybackButtons() {
        for (PlaybackButton link : playbackButtons) {
            boolean playing = player.isPlaying(link.source());
            link.button()
                    .setText(
                            playing
                                    ? R.string.shopping_recording_stop
                                    : R.string.shopping_recording_play);
            link.button()
                    .setContentDescription(
                            activity.getString(
                                    playing
                                            ? R.string.shopping_recording_stop_for
                                            : R.string.shopping_recording_play_for,
                                    link.item()));
        }
    }

    private void playRecording(String source) {
        File audio = RecordingLinks.audioFor(recordingDirectory, source);
        if (audio == null) {
            player.stop();
            shoppingSignature = "";
            refresh();
            Toast.makeText(activity, R.string.shopping_recording_unavailable, Toast.LENGTH_SHORT)
                    .show();
        } else {
            player.toggle(source, audio);
        }
    }

    private void updateItems() {
        try {
            JSONArray items = ShoppingStore.items(activity);
            String current = items.toString();
            if (current.equals(shoppingSignature) && shopping.getChildCount() > 0) return;
            shoppingSignature = current;
            shopping.removeAllViews();
            playbackButtons.clear();
            View firstMatch = null;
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
                String source = item.optString("source");
                boolean linked = RecordingLinks.validSource(source);
                boolean highlighted = source.equals(focusedRecording);
                if (highlighted && firstMatch == null) firstMatch = entry;
                entry.setBackground(views.shape(highlighted ? SELECTED : CARD, 16));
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
                LinearLayout itemContent = views.column();
                itemContent.addView(box);
                views.grow(entry, itemContent);
                if (linked && RecordingLinks.audioFor(recordingDirectory, source) != null) {
                    Button play =
                            views.action(
                                    activity.getString(R.string.shopping_recording_play),
                                    ACCENT,
                                    0,
                                    () -> playRecording(source));
                    entry.addView(play);
                    playbackButtons.add(new PlaybackButton(play, source, name));
                } else if (linked) {
                    TextView unavailable =
                            views.label(
                                    activity.getString(R.string.shopping_recording_unavailable),
                                    12,
                                    MUTED);
                    views.pad(unavailable, 8, 0, 0, 6);
                    itemContent.addView(unavailable);
                }
                entry.addView(views.action("Edit", ACCENT, 0, () -> editItem(id, name)));
                shopping.addView(entry);
                views.gap(shopping, 6);
            }
            refreshPlaybackButtons();
            recordingContext.setVisibility(focusedRecording == null ? View.GONE : View.VISIBLE);
            if (focusedRecording != null) {
                recordingContext.setText(
                        firstMatch == null
                                ? R.string.shopping_recording_items_removed
                                : R.string.shopping_recording_section);
            }
            if (scrollToRecording) {
                scrollToRecording = false;
                View target = firstMatch == null ? recordingContext : firstMatch;
                scroll.post(
                        () -> {
                            if (!target.isAttachedToWindow()) return;
                            Rect bounds = new Rect();
                            target.getDrawingRect(bounds);
                            scroll.offsetDescendantRectToMyCoords(target, bounds);
                            scroll.smoothScrollTo(0, Math.max(0, bounds.top - views.dp(8)));
                        });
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
