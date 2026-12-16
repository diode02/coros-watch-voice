package dev.watchvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.storage.RecordingFiles;
import dev.watchvoice.storage.RecordingLinks;
import dev.watchvoice.storage.ShoppingStore;
import dev.watchvoice.storage.VoiceInbox;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A searchable, audio-backed view of recordings that did not add items to Shopping. */
final class InboxPanel {
    private static final long REFRESH_MS = 2_500;
    private final Activity activity;
    private final UiViews views;
    private final File directory;
    private final VoiceInbox inbox = new VoiceInbox();
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final RecordingPlayer player;
    private final LinearLayout root;
    private final EditText search;
    private final Button clear;
    private final TextView empty;
    private final NotesAdapter adapter = new NotesAdapter();
    private final DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
    private List<VoiceInbox.Note> notes = List.of(), results = List.of();
    private boolean loading, loaded, closed;
    private long nextRead;
    private AlertDialog detailDialog;
    private String detailSource;

    InboxPanel(Activity activity, UiViews views, String initialQuery) {
        this.activity = activity;
        this.views = views;
        directory = RecordingFiles.directory(activity);
        player = new RecordingPlayer(this::updatePlayback, () -> notice("Could not play this recording."));
        root = views.column();
        root.setFocusableInTouchMode(true);
        views.pad(root, 20, 3, 20, 0);
        TextView title = views.title("Voice Inbox", 22);
        title.setAccessibilityHeading(true);
        root.addView(title);
        TextView subtitle = views.label("Voice notes that didn’t add items to Shopping.", 14, views.muted());
        views.pad(subtitle, 0, 4, 0, 8);
        root.addView(subtitle);

        LinearLayout searchRow = views.row();
        searchRow.setBackground(views.shape(views.surface(), 14));
        search = new EditText(activity);
        search.setSingleLine(true);
        search.setSaveEnabled(false);
        search.setHint("Search notes");
        search.setContentDescription("Search voice notes");
        search.setTextColor(views.text());
        search.setHintTextColor(views.muted());
        search.setBackground(null);
        search.setMinHeight(views.dp(48));
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        views.pad(search, 14, 0, 8, 0);
        views.grow(searchRow, search);
        clear = views.action("Clear", views.accent(), 0, () -> search.setText(""));
        clear.setContentDescription("Clear note search");
        searchRow.addView(clear);
        root.addView(searchRow);
        views.gap(root, 8);

        FrameLayout body = new FrameLayout(activity);
        root.addView(body, new LinearLayout.LayoutParams(UiViews.MATCH, 0, 1));
        ListView list = new ListView(activity);
        list.setDivider(null);
        list.setItemsCanFocus(true);
        list.setClipToPadding(false);
        views.pad(list, 0, 0, 0, 10);
        body.addView(list, new FrameLayout.LayoutParams(UiViews.MATCH, UiViews.MATCH));
        empty = views.label("", 15, views.muted());
        empty.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        views.pad(empty, 16, 24, 16, 8);
        body.addView(empty, new FrameLayout.LayoutParams(UiViews.MATCH, UiViews.MATCH));
        list.setEmptyView(empty);
        list.setAdapter(adapter);

        search.setText(initialQuery);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                render();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        render();
    }

    View view() { return root; }
    String searchQuery() { return search.getText().toString(); }

    void open() {
        nextRead = 0;
        refresh();
    }

    void refresh() {
        long now = SystemClock.elapsedRealtime();
        if (closed || loading || now < nextRead) return;
        loading = true;
        nextRead = now + REFRESH_MS;
        reader.execute(() -> {
            Set<String> sources;
            try {
                sources = RecordingLinks.shoppingSources(ShoppingStore.items(activity));
            } catch (IllegalStateException unavailable) {
                sources = Set.of(); // Explicit successful action metadata still excludes those notes.
            }
            List<VoiceInbox.Note> newNotes = inbox.read(directory, sources);
            activity.runOnUiThread(() -> {
                loading = false;
                if (closed) return;
                if (!loaded || !notes.equals(newNotes)) {
                    loaded = true;
                    notes = newNotes;
                    render();
                }
            });
        });
    }

    private void render() {
        String query = searchQuery();
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        results = VoiceInbox.search(notes, query);
        empty.setText(!loaded ? "Loading voice notes…"
                : !query.trim().isEmpty() ? "No notes match your search."
                : "No voice notes yet. Record an idea or a note from your watch.");
        adapter.notifyDataSetChanged();
    }

    private void toggle(VoiceInbox.Note note) {
        File audio = RecordingLinks.audioFor(directory, note.source());
        if (audio == null) {
            notice("The original recording is no longer available.");
            nextRead = 0;
            refresh();
            return;
        }
        player.toggle(note.source(), audio);
    }

    private void showNote(VoiceInbox.Note note) {
        hideKeyboard();
        String when = dates.format(new Date(note.recordedAt()));
        String body = note.transcript().isEmpty()
                ? "No transcript is available. You can still play the original recording."
                : note.transcript();
        if (!note.error().isEmpty()) body += "\n\n" + note.error();
        TextView text = views.label(body, 16, views.text());
        text.setTextIsSelectable(true);
        views.pad(text, 22, 10, 22, 10);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(text);
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Voice note · " + when)
                .setView(scroll)
                .setPositiveButton("Done", null)
                .setNeutralButton("Play audio", null);
        if (!note.transcript().isEmpty()) {
            builder.setNegativeButton("Copy text", (dialog, which) -> {
                ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
                clipboard.setPrimaryClip(ClipData.newPlainText("Voice note", note.transcript()));
            });
        }
        detailDialog = builder.create();
        detailSource = note.source();
        detailDialog.setOnShowListener(ignored -> {
            detailDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> toggle(note));
            updatePlayback();
        });
        detailDialog.setOnDismissListener(ignored -> {
            detailDialog = null;
            detailSource = null;
            if (player.isPlaying(note.source())) player.stop();
        });
        detailDialog.show();
    }

    private void updatePlayback() {
        adapter.notifyDataSetChanged();
        if (detailDialog != null && detailDialog.isShowing()) {
            Button play = detailDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (play != null) play.setText(player.isPlaying(detailSource) ? "Stop audio" : "Play audio");
        }
    }

    private void hideKeyboard() {
        if (!search.hasFocus()) return;
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    private void notice(String text) { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show(); }
    void releasePlayer() { player.stop(); }

    void dismissPage() {
        hideKeyboard();
        if (detailDialog != null) detailDialog.dismiss();
        releasePlayer();
    }

    void close() {
        closed = true;
        dismissPage();
        reader.shutdownNow();
    }

    private final class NotesAdapter extends BaseAdapter {
        @Override public int getCount() { return results.size(); }
        @Override public VoiceInbox.Note getItem(int position) { return results.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            NoteRow row;
            if (recycled != null && recycled.getTag() instanceof NoteRow existing) row = existing;
            else row = new NoteRow();
            row.bind(getItem(position));
            return row.wrapper;
        }
    }

    private final class NoteRow {
        final LinearLayout wrapper = views.column();
        final LinearLayout copy = views.column();
        final TextView title = views.title("", 16);
        final TextView info = views.label("", 13, views.muted());
        final Button play = views.action("", views.accent(), views.selected(), () -> toggle(note()));
        VoiceInbox.Note item;

        private VoiceInbox.Note note() { return item; }

        NoteRow() {
            views.pad(wrapper, 0, 0, 0, 8);
            LinearLayout row = views.row();
            row.setBackground(views.shape(views.surface(), 14));
            views.pad(row, 10, 5, 10, 5);
            wrapper.addView(row);
            copy.setMinimumHeight(views.dp(48));
            copy.setBackground(views.surface(0, 10));
            views.pad(copy, 4, 6, 8, 6);
            copy.setOnClickListener(v -> showNote(item));
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(title);
            views.pad(info, 0, 4, 0, 0);
            copy.addView(info);
            views.grow(row, copy);
            row.addView(play);
            wrapper.setTag(this);
        }

        void bind(VoiceInbox.Note note) {
            item = note;
            String when = dates.format(new Date(note.recordedAt()));
            title.setText(note.transcript().isEmpty() ? "Audio note" : note.transcript());
            info.setText(when + (note.transcript().isEmpty() ? " · No transcript" : ""));
            copy.setContentDescription("Open voice note from " + when
                    + (note.transcript().isEmpty() ? "" : ": " + note.transcript()
                            .substring(0, Math.min(note.transcript().length(), 120))));
            boolean playing = player.isPlaying(note.source());
            play.setText(playing ? "Stop" : "Play");
            play.setContentDescription((playing ? "Stop" : "Play") + " voice note from " + when);
        }
    }
}
