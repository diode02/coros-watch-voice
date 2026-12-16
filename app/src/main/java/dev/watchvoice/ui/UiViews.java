package dev.watchvoice.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared visual primitives for the native screens. */
final class UiViews {
    private final Context context;

    UiViews(Context context) {
        this.context = context;
    }

    static final int BG = 0xff101719,
            CARD = 0xff1a2528,
            EDGE = 0xff334447,
            TEXT = 0xffedf6f3,
            MUTED = 0xffafc4c0,
            ACCENT = 0xffa5f2d3,
            INK = 0xff0a3b2e,
            SELECTED = 0xff26473e,
            ERROR = 0xffffb4aa;
    static final int MATCH = -1, WRAP = -2;

    int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    TextView label(String value, int size, int color) {
        TextView v = new TextView(context);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    TextView title(String value, int size) {
        TextView v = label(value, size, TEXT);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    LinearLayout row() {
        LinearLayout v = new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    RippleDrawable surface(int color, int radius) {
        return new RippleDrawable(
                ColorStateList.valueOf(0x33a5f2d3),
                shape(color, radius),
                shape(Color.WHITE, radius));
    }

    Button action(String label, int color, int fill, Runnable run) {
        Button b = new Button(context);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(color);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(13), 0, dp(13), 0);
        b.setBackground(surface(fill, 18));
        b.setOnClickListener(v -> run.run());
        return b;
    }

    ImageButton icon(int drawable, String description, Runnable run) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(drawable);
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setImageTintList(ColorStateList.valueOf(ACCENT));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setBackground(surface(CARD, 24));
        button.setPadding(0, 0, 0, 0);
        button.setOnClickListener(v -> run.run());
        return button;
    }

    void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }

    void gap(LinearLayout list, int height) {
        list.addView(new View(context), new LinearLayout.LayoutParams(1, dp(height)));
    }

    void grow(LinearLayout row, View v) {
        row.addView(v, new LinearLayout.LayoutParams(0, WRAP, 1));
    }
}
