package dev.watchvoice.ui;

import android.media.AudioAttributes;
import android.media.MediaPlayer;

import java.io.File;

/** One asynchronous player, released when its panel is hidden or the activity pauses. */
final class RecordingPlayer {
    private final Runnable changed;
    private final Runnable failed;
    private MediaPlayer player;
    private String source;

    RecordingPlayer(Runnable changed, Runnable failed) {
        this.changed = changed;
        this.failed = failed;
    }

    boolean isPlaying(String recording) {
        return recording != null && recording.equals(source);
    }

    void toggle(String recording, File audio) {
        boolean wasPlaying = isPlaying(recording);
        stop();
        if (wasPlaying) return;
        try {
            MediaPlayer next = new MediaPlayer();
            player = next;
            source = recording;
            next.setAudioAttributes(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build());
            next.setDataSource(audio.getPath());
            next.setOnPreparedListener(
                    p -> {
                        if (p != player) return;
                        try {
                            p.start();
                        } catch (IllegalStateException unavailable) {
                            fail();
                        }
                    });
            next.setOnCompletionListener(
                    p -> {
                        if (p == player) stop();
                    });
            next.setOnErrorListener(
                    (p, what, extra) -> {
                        if (p == player) fail();
                        return true;
                    });
            next.prepareAsync();
            changed.run();
        } catch (Exception unavailable) {
            fail();
        }
    }

    void stop() {
        if (player == null) return;
        MediaPlayer old = player;
        player = null;
        source = null;
        old.release();
        changed.run();
    }

    private void fail() {
        stop();
        failed.run();
    }
}
