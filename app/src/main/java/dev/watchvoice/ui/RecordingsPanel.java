package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.ACCENT;
import static dev.watchvoice.ui.UiViews.CARD;
import static dev.watchvoice.ui.UiViews.ERROR;
import static dev.watchvoice.ui.UiViews.INK;
import static dev.watchvoice.ui.UiViews.MATCH;
import static dev.watchvoice.ui.UiViews.MUTED;
import static dev.watchvoice.ui.UiViews.SELECTED;
import static dev.watchvoice.ui.UiViews.WRAP;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.storage.RecordingFiles;
import dev.watchvoice.storage.RecordingLinks;
import dev.watchvoice.storage.ShoppingStore;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class RecordingsPanel {
    private final Activity activity;
    private final UiViews views;
    private final Runnable onSelectionChanged;
    private final Consumer<String> openShopping;
    private final Consumer<String> openReminder;
    private final RecordingPlayer player;
    private Set<String> shoppingSources = Collections.emptySet();
    private final LinearLayout content;
    private final File directory;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService filesIo = Executors.newSingleThreadExecutor();
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean selecting, deleting, refreshing, closed;
    private TextView selectionCount, recordingCount, emptyState;
    private LinearLayout selectionBar, normalBar;
    private Button deleteSelected, selectAll;
    private ListView recordingList;
    private File[] files = new File[0];
    private String listSignature;
    private BaseAdapter recordingAdapter;

    RecordingsPanel(
            Activity activity,
            UiViews views,
            Bundle state,
            Runnable onSelectionChanged,
            Consumer<String> openShopping,
            Consumer<String> openReminder) {
        this.activity = activity;
        this.views = views;
        this.onSelectionChanged = onSelectionChanged;
        this.openShopping = openShopping;
        this.openReminder = openReminder;
        player =
                new RecordingPlayer(
                        () -> {
                            if (recordingAdapter != null) recordingAdapter.notifyDataSetChanged();
                        },
                        () -> notice(activity.getString(R.string.recording_play_failed)));
        directory = RecordingFiles.directory(activity);
        if (state != null) {
            selecting = state.getBoolean("selecting");
            ArrayList<String> names = state.getStringArrayList("selected");
            if (names != null) selected.addAll(names);
        }
        content = views.column();
        LinearLayout header = views.column();
        views.pad(header, 20, 0, 20, 6);
        content.addView(header);
        normalBar = views.row();
        LinearLayout summary = views.column();
        summary.addView(views.title("Recordings", 22));
        recordingCount = views.label("", 13, MUTED);
        summary.addView(recordingCount);
        views.grow(normalBar, summary);
        normalBar.addView(views.action("Select", ACCENT, 0, () -> toggleSelection(null)));
        header.addView(normalBar);

        selectionBar = views.column();
        header.addView(selectionBar);
        LinearLayout selectionHeader = views.row();
        selectionHeader.addView(views.action("Cancel", ACCENT, 0, this::endSelection));
        selectionCount = views.title("", 17);
        selectionCount.setGravity(Gravity.CENTER);
        selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        views.grow(selectionHeader, selectionCount);
        selectAll = views.action("Select all", ACCENT, 0, this::toggleAll);
        selectionHeader.addView(selectAll);
        selectionBar.addView(selectionHeader);
        deleteSelected =
                views.action(
                        "Delete selected",
                        ERROR,
                        CARD,
                        () -> confirmDelete(new ArrayList<>(selected)));
        selectionBar.addView(deleteSelected, new LinearLayout.LayoutParams(MATCH, WRAP));

        recordingList = new ListView(activity);
        recordingList.setDivider(null);
        recordingList.setDividerHeight(0);
        recordingList.setClipToPadding(false);
        views.pad(recordingList, 20, 2, 20, 12);
        recordingList.setSelector(android.R.color.transparent);
        recordingAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return files.length;
                    }

                    @Override
                    public File getItem(int position) {
                        return files[position];
                    }

                    @Override
                    public long getItemId(int position) {
                        return position;
                    }

                    @Override
                    public View getView(
                            int position, View convertView, android.view.ViewGroup parent) {
                        return recordingRow(getItem(position));
                    }
                };
        recordingList.setAdapter(recordingAdapter);
        content.addView(recordingList, new LinearLayout.LayoutParams(MATCH, 0, 1));
        emptyState =
                views.label(
                        "No recordings yet\n\n"
                                + "Connect your watch, then hold its voice button and speak. Saved"
                                + " recordings will appear here.",
                        16,
                        MUTED);
        emptyState.setGravity(Gravity.CENTER);
        views.pad(emptyState, 32, 12, 32, 24);
        content.addView(emptyState, new LinearLayout.LayoutParams(MATCH, 0, 1));
    }

    View view() {
        return content;
    }

    boolean isSelecting() {
        return selecting;
    }

    void saveState(Bundle state) {
        state.putBoolean("selecting", selecting);
        state.putStringArrayList("selected", new ArrayList<>(selected));
    }

    void close() {
        closed = true;
        releasePlayer();
        filesIo.shutdown();
    }

    void refresh() {
        if (refreshing || closed) return;
        refreshing = true;
        filesIo.execute(
                () -> {
                    File[] fresh = RecordingFiles.list(directory);
                    StringBuilder signature = new StringBuilder();
                    for (File f : fresh) {
                        File wav = RecordingFiles.sidecar(f, ".wav");
                        File meta = RecordingFiles.sidecar(f, ".json");
                        File speech = RecordingFiles.sidecar(f, ".speech.json");
                        signature
                                .append(f.getName())
                                .append(':')
                                .append(wav.isFile())
                                .append(':')
                                .append(meta.length())
                                .append(':')
                                .append(speech.length())
                                .append(':')
                                .append(speech.lastModified())
                                .append(';');
                    }
                    Set<String> sources = loadShoppingSources();
                    ui.post(
                            () -> {
                                if (closed) return;
                                refreshing = false;
                                String next = signature.toString();
                                if (!next.equals(listSignature)
                                        || !sources.equals(shoppingSources)) {
                                    shoppingSources = sources;
                                    listSignature = next;
                                    files = fresh;
                                    Set<String> names = new HashSet<>();
                                    for (File f : files) names.add(f.getName());
                                    selected.retainAll(names);
                                    if (files.length == 0) selecting = false;
                                    recordingAdapter.notifyDataSetChanged();
                                }
                                selectionViews();
                            });
                });
    }

    private Set<String> loadShoppingSources() {
        try {
            return RecordingLinks.shoppingSources(ShoppingStore.items(activity));
        } catch (IllegalStateException unreadableList) {
            return Collections.emptySet();
        }
    }

    private void selectionViews() {
        onSelectionChanged.run();
        normalBar.setVisibility(selecting ? View.GONE : View.VISIBLE);
        selectionBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        normalBar.getChildAt(1).setEnabled(files.length > 0);
        normalBar.getChildAt(1).setAlpha(files.length > 0 ? 1f : .4f);
        recordingList.setVisibility(files.length == 0 ? View.GONE : View.VISIBLE);
        emptyState.setVisibility(files.length == 0 ? View.VISIBLE : View.GONE);
        recordingCount.setText(
                activity.getResources()
                        .getQuantityString(R.plurals.recording_count, files.length, files.length));
        selectionCount.setText(activity.getString(R.string.selection_count, selected.size()));
        selectAll.setText(areAllSelected() ? R.string.deselect_all : R.string.select_all);
        selectAll.setEnabled(!deleting);
        boolean enabled = !selected.isEmpty() && !deleting;
        deleteSelected.setEnabled(enabled);
        deleteSelected.setAlpha(enabled ? 1f : .45f);
        deleteSelected.setText(
                deleting
                        ? R.string.deleting
                        : areAllSelected()
                                ? R.string.delete_all_recordings
                                : R.string.delete_selected);
    }

    private boolean areAllSelected() {
        return files.length > 0 && selected.size() == files.length;
    }

    private void toggleSelection(File file) {
        if (deleting || files.length == 0) return;
        if (!selecting) {
            selecting = true;
            releasePlayer();
        }
        if (file != null && !selected.add(file.getName())) selected.remove(file.getName());
        selectionViews();
        recordingAdapter.notifyDataSetChanged();
    }

    void endSelection() {
        selecting = false;
        selected.clear();
        selectionViews();
        recordingAdapter.notifyDataSetChanged();
    }

    private void toggleAll() {
        if (deleting) return;
        boolean all = areAllSelected();
        selected.clear();
        if (!all) for (File f : files) selected.add(f.getName());
        selectionViews();
        recordingAdapter.notifyDataSetChanged();
    }

    private View recordingRow(File ogg) {
        String name = ogg.getName();
        boolean checked = selected.contains(name);
        LinearLayout wrapper = views.column();
        views.pad(wrapper, 0, 0, 0, 8);
        LinearLayout entry = views.row();
        entry.setBackground(views.surface(checked ? SELECTED : CARD, 19));
        views.pad(entry, 9, 7, 5, 7);
        wrapper.addView(entry);
        File wav = RecordingFiles.sidecar(ogg, ".wav");
        File audio = wav.isFile() ? wav : ogg;
        JSONObject metadata = readJson(RecordingFiles.sidecar(ogg, ".json"));
        JSONObject speech = readJson(RecordingFiles.sidecar(ogg, ".speech.json"));
        String time =
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(new Date(ogg.lastModified()));
        String transcript = speech.optString("text", "").trim();
        boolean playing = player.isPlaying(name);
        if (selecting) {
            CheckBox box = new CheckBox(activity);
            box.setChecked(checked);
            box.setMinWidth(views.dp(48));
            box.setMinHeight(views.dp(48));
            box.setButtonTintList(ColorStateList.valueOf(ACCENT));
            box.setContentDescription("Select recording from " + time);
            box.setOnClickListener(v -> toggleSelection(ogg));
            entry.addView(box);
        } else {
            Button play =
                    views.action(
                            playing ? "■" : "▶",
                            playing ? INK : ACCENT,
                            playing ? ACCENT : SELECTED,
                            () -> player.toggle(name, audio));
            play.setTextSize(17);
            play.setContentDescription((playing ? "Stop" : "Play") + " recording from " + time);
            play.setPadding(0, 0, 0, 0);
            entry.addView(play, new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
            play.setOnLongClickListener(
                    v -> {
                        toggleSelection(ogg);
                        return true;
                    });
        }
        LinearLayout copy = views.column();
        views.pad(copy, 12, 4, 0, 4);
        views.grow(entry, copy);
        TextView description = views.title(transcript.isEmpty() ? time : transcript, 16);
        description.setMaxLines(2);
        description.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(description);
        double duration = metadata.optDouble("durationSeconds", -1);
        String secondary = transcript.isEmpty() ? "Voice recording" : time;
        if (duration >= 0)
            secondary += "  ·  " + String.format(Locale.getDefault(), "%.1f s", duration);
        if (metadata.has("complete") && !metadata.optBoolean("complete"))
            secondary += "  ·  Partial";
        TextView detail = views.label(secondary, 13, MUTED);
        views.pad(detail, 0, 4, 0, 0);
        copy.addView(detail);
        RecordingLinks.ActionStatus action =
                RecordingLinks.actionStatus(speech, shoppingSources.contains(name));
        boolean shoppingAction = action == RecordingLinks.ActionStatus.SHOPPING_ADDED;
        boolean reminderAction = action == RecordingLinks.ActionStatus.REMINDER_SET;
        if ((shoppingAction || reminderAction) && !selecting) {
            Button open =
                    views.action(
                            activity.getString(
                                    shoppingAction
                                            ? R.string.recording_action_shopping_open
                                            : R.string.recording_action_reminder_open),
                            ACCENT,
                            0,
                            () -> (shoppingAction ? openShopping : openReminder).accept(name));
            open.setTextSize(13);
            open.setContentDescription(
                    activity.getString(
                            shoppingAction
                                    ? R.string.recording_open_shopping
                                    : R.string.recording_open_reminder));
            copy.addView(open);
        } else {
            int label =
                    switch (action) {
                        case SHOPPING_ADDED -> R.string.recording_action_shopping;
                        case REMINDER_SET -> R.string.recording_action_reminder;
                        case NOT_CONFIRMED -> R.string.recording_action_pending;
                        case NONE -> R.string.recording_action_none;
                    };
            TextView status = views.label(activity.getString(label), 13, MUTED);
            views.pad(status, 0, 4, 0, 0);
            copy.addView(status);
        }
        if (selecting) {
            entry.setOnClickListener(v -> toggleSelection(ogg));
            entry.setSelected(checked);
        } else {
            entry.setOnLongClickListener(
                    v -> {
                        toggleSelection(ogg);
                        return true;
                    });
            copy.setOnClickListener(v -> recordingDetails(time, transcript, metadata, speech));
            copy.setOnLongClickListener(
                    v -> {
                        toggleSelection(ogg);
                        return true;
                    });
            Button more = views.action("⋮", MUTED, 0, () -> {});
            more.setTextSize(24);
            more.setPadding(0, 0, 0, 0);
            more.setContentDescription("Recording actions for " + time);
            more.setOnClickListener(
                    v -> {
                        PopupMenu menu = new PopupMenu(activity, more);
                        menu.getMenu()
                                .add("Share audio")
                                .setOnMenuItemClickListener(
                                        i -> {
                                            share(audio);
                                            return true;
                                        });
                        menu.getMenu()
                                .add("Recording details")
                                .setOnMenuItemClickListener(
                                        i -> {
                                            recordingDetails(time, transcript, metadata, speech);
                                            return true;
                                        });
                        menu.getMenu()
                                .add("Select")
                                .setOnMenuItemClickListener(
                                        i -> {
                                            toggleSelection(ogg);
                                            return true;
                                        });
                        menu.getMenu()
                                .add("Delete recording")
                                .setOnMenuItemClickListener(
                                        i -> {
                                            confirmDelete(Collections.singletonList(name));
                                            return true;
                                        });
                        menu.show();
                    });
            entry.addView(more, new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        }
        return wrapper;
    }

    private JSONObject readJson(File file) {
        if (file.isFile())
            try {
                return new JSONObject(
                        new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        return new JSONObject();
    }

    private void recordingDetails(
            String time, String transcript, JSONObject metadata, JSONObject speech) {
        String detail = transcript.isEmpty() ? "No transcript available." : transcript;
        if (metadata.has("complete") && !metadata.optBoolean("complete"))
            detail += "\n\nPartial recording: " + metadata.optString("reason", "interrupted");
        String action = speech.optString("action", "");
        if (!action.isEmpty()) detail += "\n\n" + action;
        new AlertDialog.Builder(activity)
                .setTitle(time)
                .setMessage(detail)
                .setPositiveButton("Done", null)
                .show();
    }

    private void confirmDelete(List<String> names) {
        if (names.isEmpty() || deleting) return;
        int n = names.size();
        String heading = n == 1 ? "Delete recording?" : "Delete " + n + " recordings?";
        new AlertDialog.Builder(activity)
                .setTitle(heading)
                .setMessage(
                        "Deletes the audio and transcripts from Watch Voice on this device."
                            + " Shopping items and copies shared elsewhere are kept. This can’t be"
                            + " undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> delete(names))
                .show();
    }

    private void delete(List<String> names) {
        if (deleting) return;
        if (names.stream().anyMatch(player::isPlaying)) releasePlayer();
        deleting = true;
        selectionViews();
        filesIo.execute(
                () -> {
                    RecordingFiles.Deletion result = RecordingFiles.delete(directory, names);
                    ui.post(
                            () -> {
                                if (closed) return;
                                deleting = false;
                                selected.retainAll(result.failed);
                                if (selected.isEmpty()) selecting = false;
                                selectionViews();
                                refresh();
                                if (result.failed.isEmpty()) {
                                    notice(
                                            result.deleted == 1
                                                    ? "Recording deleted"
                                                    : result.deleted + " recordings deleted");
                                } else {
                                    notice(
                                            "Deleted "
                                                    + result.deleted
                                                    + "; couldn’t delete "
                                                    + result.failed.size()
                                                    + ". Try again.");
                                }
                            });
                });
    }

    private void notice(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    void releasePlayer() {
        player.stop();
    }

    private void share(File file) {
        Uri uri = Uri.parse("content://dev.watchvoice.audio/" + file.getName());
        Intent send =
                new Intent(Intent.ACTION_SEND)
                        .setType(file.getName().endsWith(".wav") ? "audio/wav" : "audio/ogg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Watch recording", uri));
        activity.startActivity(Intent.createChooser(send, "Share recording"));
    }
}
