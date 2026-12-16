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

import dev.watchvoice.R;

/** Shared visual primitives for the native screens. */
final class UiViews {
    private final Context context;

    UiViews(Context context) {
        this.context = context;
    }

    int background() { return context.getColor(R.color.wrist_background); }
    int surface() { return context.getColor(R.color.wrist_surface); }
    int text() { return context.getColor(R.color.wrist_text); }
    int muted() { return context.getColor(R.color.wrist_muted); }
    int accent() { return context.getColor(R.color.wrist_accent); }
    int onAccent() { return context.getColor(R.color.wrist_on_accent); }
    int selected() { return context.getColor(R.color.wrist_selected); }
    int error() { return context.getColor(R.color.wrist_error); }
    int warning() { return context.getColor(R.color.wrist_warning); }
    int onWarning() { return context.getColor(R.color.wrist_on_warning); }
    int ripple() { return context.getColor(R.color.wrist_ripple); }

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
        TextView v = label(value, size, text());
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
                ColorStateList.valueOf(ripple()),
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
        button.setImageTintList(ColorStateList.valueOf(text()));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setBackground(surface(surface(), 16));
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
