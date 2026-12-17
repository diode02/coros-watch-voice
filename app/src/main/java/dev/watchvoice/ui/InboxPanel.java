package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.MATCH;
import static dev.watchvoice.ui.UiViews.WRAP;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.view.Gravity;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.storage.InboxSearch;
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

final class InboxPanel {
    private final Activity activity;
    private final UiViews views;
    private final Runnable onSelectionChanged;
    private final Consumer<String> openShopping;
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
    private Button deleteSelected, selectAll, clearSearch;
    private LinearLayout searchRow;
    private final EditText search;
    private ListView recordingList;
    private File[] files = new File[0];
    private String listSignature, appliedQuery = "";
    private BaseAdapter recordingAdapter;
    private AlertDialog noteDialog;
    private String noteSource;

    InboxPanel(
            Activity activity,
            UiViews views,
            Bundle state,
            Runnable onSelectionChanged,
            Consumer<String> openShopping) {
        this.activity = activity;
        this.views = views;
        this.onSelectionChanged = onSelectionChanged;
        this.openShopping = openShopping;
        player =
                new RecordingPlayer(
                        () -> {
                            if (recordingAdapter != null) recordingAdapter.notifyDataSetChanged();
                            if (noteDialog != null && noteDialog.isShowing()) {
                                Button play = noteDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                                if (play != null) play.setText(playerLabel());
                            }
                        },
                        () -> notice(activity.getString(R.string.recording_play_failed)));
        directory = RecordingFiles.directory(activity);
        if (state != null) {
            selecting = state.getBoolean("selecting");
            ArrayList<String> names = state.getStringArrayList("selected");
            if (names != null) selected.addAll(names);
        }
        content = views.column();
        content.setFocusableInTouchMode(true);
        LinearLayout header = views.column();
        views.pad(header, 20, 0, 20, 6);
        content.addView(header);
        normalBar = views.row();
        LinearLayout summary = views.column();
        summary.addView(views.title("Voice Inbox", 22));
        recordingCount = views.label("", 13, views.muted());
        summary.addView(recordingCount);
        views.grow(normalBar, summary);
        normalBar.addView(views.action("Select", views.accent(), 0, () -> toggleSelection(null)));
        header.addView(normalBar);

        searchRow = views.row();
        searchRow.setBackground(views.shape(views.surface(), 14));
        search = new EditText(activity);
        search.setSingleLine(true);
        search.setSaveEnabled(false);
        search.setHint("Search transcripts");
        search.setContentDescription("Search Inbox");
        search.setTextColor(views.text());
        search.setHintTextColor(views.muted());
        search.setBackground(null);
        search.setMinHeight(views.dp(48));
        views.pad(search, 14, 0, 8, 0);
        views.grow(searchRow, search);
        clearSearch = views.action("Clear", views.accent(), 0, () -> search.setText(""));
        clearSearch.setContentDescription("Clear Inbox search");
        searchRow.addView(clearSearch);
        header.addView(searchRow);
        views.gap(header, 6);
        if (state != null) search.setText(state.getString("inboxQuery", ""));
        clearSearch.setVisibility(search.length() == 0 ? View.GONE : View.VISIBLE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                clearSearch.setVisibility(value.length() == 0 ? View.GONE : View.VISIBLE);
                selectionViews();
                refresh();
            }
            @Override public void afterTextChanged(Editable value) {}
        });

        selectionBar = views.column();
        header.addView(selectionBar);
        LinearLayout selectionHeader = views.row();
        selectionHeader.addView(views.action("Cancel", views.accent(), 0, this::endSelection));
        selectionCount = views.title("", 17);
        selectionCount.setGravity(Gravity.CENTER);
        selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        views.grow(selectionHeader, selectionCount);
        selectAll = views.action("Select all", views.accent(), 0, this::toggleAll);
        selectionHeader.addView(selectAll);
        selectionBar.addView(selectionHeader);
        deleteSelected =
                views.action(
                        "Delete selected",
                        views.error(),
                        views.surface(),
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
                                                        "No recordings yet. Connect in Settings, then speak into your watch.",
                        16,
                        views.muted());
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
        state.putString("inboxQuery", search.getText().toString());
    }

    void close() {
        closed = true;
        dismissPage();
        filesIo.shutdown();
    }

    void refresh() {
        if (refreshing || closed) return;
        refreshing = true;
        String query = search.getText().toString().trim();
        filesIo.execute(
                () -> {
                    File[] fresh = RecordingFiles.list(directory);
                    StringBuilder signature = new StringBuilder();
                    List<File> matching = new ArrayList<>();
                    java.util.function.Predicate<String> filter = InboxSearch.forQuery(query);
                    for (File f : fresh) {
                        File wav = RecordingFiles.sidecar(f, ".wav");
                        File meta = RecordingFiles.sidecar(f, ".json");
                        File speech = RecordingFiles.sidecar(f, ".speech.json");
                        if (!query.isEmpty()
                                && !filter.test(readJson(speech).optString("text", ""))) {
                            continue;
                        }
                        matching.add(f);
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
                                if (!query.equals(search.getText().toString().trim())) {
                                    refresh();
                                    return;
                                }
                                String next = signature.toString();
                                appliedQuery = query;
                                if (!next.equals(listSignature)
                                        || !sources.equals(shoppingSources)) {
                                    shoppingSources = sources;
                                    listSignature = next;
                                    files = matching.toArray(new File[0]);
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
        searchRow.setVisibility(selecting ? View.GONE : View.VISIBLE);
        emptyState.setText(appliedQuery.isEmpty()
                ? "No recordings yet. Connect in Settings, then speak into your watch."
                : "No recordings match your search.");
        boolean canSelect = files.length > 0 && appliedQuery.equals(search.getText().toString().trim());
        normalBar.getChildAt(1).setEnabled(canSelect);
        normalBar.getChildAt(1).setAlpha(canSelect ? 1f : .4f);
        recordingList.setVisibility(files.length == 0 ? View.GONE : View.VISIBLE);
        emptyState.setVisibility(files.length == 0 ? View.VISIBLE : View.GONE);
        recordingCount.setText(
                activity.getResources()
                        .getQuantityString(R.plurals.recording_count, files.length, files.length));
        selectionCount.setText(activity.getString(R.string.selection_count, selected.size()));
        selectAll.setText(areAllSelected() ? activity.getString(R.string.deselect_all)
                : appliedQuery.isEmpty() ? activity.getString(R.string.select_all) : "Select results");
        selectAll.setEnabled(!deleting);
        boolean enabled = !selected.isEmpty() && !deleting;
        deleteSelected.setEnabled(enabled);
        deleteSelected.setAlpha(enabled ? 1f : .45f);
        deleteSelected.setText(
                deleting
                        ? R.string.deleting
                        : areAllSelected() && appliedQuery.isEmpty()
                                ? R.string.delete_all_recordings
                                : R.string.delete_selected);
    }

    private boolean areAllSelected() {
        return files.length > 0 && selected.size() == files.length;
    }

    private void toggleSelection(File file) {
        if (deleting || files.length == 0 || !appliedQuery.equals(search.getText().toString().trim())) return;
        if (!selecting) {
            selecting = true;
            hideKeyboard();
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
        entry.setBackground(views.surface(checked ? views.selected() : views.surface(), 19));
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
            box.setButtonTintList(ColorStateList.valueOf(views.accent()));
            box.setContentDescription("Select recording from " + time);
            box.setOnClickListener(v -> toggleSelection(ogg));
            entry.addView(box);
        } else {
            Button play =
                    views.action(
                            playing ? "■" : "▶",
                            playing ? views.onAccent() : views.accent(),
                            playing ? views.accent() : views.selected(),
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
        TextView detail = views.label(secondary, 13, views.muted());
        views.pad(detail, 0, 4, 0, 0);
        copy.addView(detail);
        RecordingLinks.ActionStatus action =
                RecordingLinks.actionStatus(speech, shoppingSources.contains(name));
        String processingError = speech.isNull("error") ? "" : speech.optString("error", "");
        if (!processingError.isEmpty()) {
            TextView problem = views.label(processingError, 13, views.error());
            views.pad(problem, 0, 4, 0, 0);
            copy.addView(problem);
        } else if (action == RecordingLinks.ActionStatus.SHOPPING_ADDED && !selecting) {
            Button open =
                    views.action(
                            activity.getString(R.string.recording_action_shopping_open),
                            views.accent(),
                            0,
                            () -> openShopping.accept(name));
            open.setTextSize(13);
            open.setPadding(0, 0, views.dp(8), 0);
            open.setContentDescription(activity.getString(R.string.recording_open_shopping));
            copy.addView(open, new LinearLayout.LayoutParams(WRAP, WRAP));
        } else {
            int label =
                    switch (action) {
                        case SHOPPING_ADDED -> R.string.recording_action_shopping;
                        case NOT_CONFIRMED -> R.string.recording_action_pending;
                        case NONE -> R.string.recording_action_none;
                    };
            TextView status = views.label(activity.getString(label), 13, views.muted());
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
            copy.setOnClickListener(v -> recordingDetails(ogg, time, transcript, metadata, speech));
            copy.setOnLongClickListener(
                    v -> {
                        toggleSelection(ogg);
                        return true;
                    });
            Button more = views.action("⋮", views.muted(), 0, () -> {});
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
                                            recordingDetails(ogg, time, transcript, metadata, speech);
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
        if (file.isFile() && file.length() <= 1_100_000)
            try {
                return new JSONObject(
                        new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        return new JSONObject();
    }

    private void recordingDetails(
            File ogg, String time, String transcript, JSONObject metadata, JSONObject speech) {
        String detail = transcript.isEmpty() ? "No transcript available." : transcript;
        if (metadata.has("complete") && !metadata.optBoolean("complete"))
            detail += "\n\nPartial recording: " + metadata.optString("reason", "interrupted");
        String action = speech.optString("action", "");
        // Keep the transcript and audio from 0.9, but hide its retired action status.
        if (!action.isEmpty()
                && !"reminder.create".equals(speech.optString(RecordingLinks.PERFORMED_ACTION))) {
            detail += "\n\n" + action;
        }
        hideKeyboard();
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(time)
                .setMessage(detail)
                .setNeutralButton("Play audio", null)
                .setPositiveButton("Done", null);
        if (!transcript.isEmpty()) {
            builder.setNegativeButton("Copy text", (dialog, which) -> {
                ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
                clipboard.setPrimaryClip(ClipData.newPlainText("Voice note", transcript));
            });
        }
        noteDialog = builder.create();
        noteSource = ogg.getName();
        noteDialog.setOnShowListener(ignored -> {
            Button play = noteDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            play.setText(playerLabel());
            play.setOnClickListener(v -> {
                File audio = RecordingLinks.audioFor(directory, ogg.getName());
                if (audio == null) notice("The original recording is no longer available.");
                else player.toggle(ogg.getName(), audio);
                play.setText(playerLabel());
            });
        });
        noteDialog.setOnDismissListener(ignored -> {
            noteDialog = null;
            noteSource = null;
            if (player.isPlaying(ogg.getName())) releasePlayer();
        });
        noteDialog.show();
    }

    private String playerLabel() {
        return player.isPlaying(noteSource) ? "Stop audio" : "Play audio";
    }

    private void hideKeyboard() {
        if (!search.hasFocus()) return;
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    void dismissPage() {
        hideKeyboard();
        if (noteDialog != null) noteDialog.dismiss();
        releasePlayer();
        if (selecting && !deleting) endSelection();
    }

    private void confirmDelete(List<String> names) {
        if (names.isEmpty() || deleting) return;
        int n = names.size();
        String heading = n == 1 ? "Delete recording?" : "Delete " + n + " recordings?";
        new AlertDialog.Builder(activity)
                .setTitle(heading)
                .setMessage(
                        "Deletes the audio and transcripts from WristSpan on this device."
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
        Uri uri = new Uri.Builder()
                .scheme("content")
                .authority(activity.getPackageName() + ".audio")
                .appendPath(file.getName())
                .build();
        Intent send =
                new Intent(Intent.ACTION_SEND)
                        .setType(file.getName().endsWith(".wav") ? "audio/wav" : "audio/ogg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Watch recording", uri));
        activity.startActivity(Intent.createChooser(send, "Share recording"));
    }
}
