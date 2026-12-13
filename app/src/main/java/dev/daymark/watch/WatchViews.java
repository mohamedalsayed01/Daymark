package dev.daymark.watch;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import androidx.wear.widget.SwipeDismissFrameLayout;

/** One scroll surface with round-screen margins and a separate, reachable stop control. */
final class WatchViews {
    static final int INK = 0xFF082D29;
    static final int SURFACE = 0xFF1B2526;
    static final int LIGHT = 0xFFEDF8F6;
    static final int MUTED = 0xFFB2C5C0;
    static final int MINT = 0xFF8FE8D4;
    static final int PEACH = 0xFFFFBA82;

    private final Context context;
    private final LinearLayout column;
    private final LinearLayout body;
    private final ScrollView scroll;
    private final int inset;
    final SwipeDismissFrameLayout root;

    WatchViews(Context context, boolean home, Runnable back) {
        this.context = context;
        root = new SwipeDismissFrameLayout(context);
        root.setBackgroundColor(Color.BLACK);
        root.addCallback(new SwipeDismissFrameLayout.Callback() {
            @Override public void onDismissed(SwipeDismissFrameLayout layout) {
                back.run();
            }
        });
        int width = context.getResources().getConfiguration().screenWidthDp;
        inset = dp(Math.round(width * 0.135f));
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(column, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(!home);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(!home);
        scroll.setFadingEdgeLength(dp(11));
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        column.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER);
        body.setPadding(inset, dp(home ? 6 : 22), inset, dp(home ? 8 : 28));
        scroll.addView(body, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    int dp(int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    void scrollBy(float axis) {
        float factor = ViewConfiguration.get(context).getScaledVerticalScrollFactor();
        scroll.smoothScrollBy(0, Math.round(-axis * factor));
    }

    void add(View view, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(gap);
        body.addView(view, params);
    }

    TextView text(CharSequence content, int sp, int color, int gap) {
        TextView label = new TextView(context);
        label.setText(content);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        label.setTextColor(color);
        label.setTextSize(sp);
        label.setLineSpacing(dp(1), 1);
        add(label, gap);
        return label;
    }

    void title(int res) {
        TextView heading = text(context.getText(res), 17, MINT, 0);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setAccessibilityHeading(true);
    }

    void note(int res) {
        text(context.getText(res), 14, MUTED, 9);
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(radius));
        shape.setColor(color);
        return shape;
    }

    private RippleDrawable ripple(int color) {
        int effect = color == SURFACE ? 0x40FFFFFF : 0x30000000;
        return new RippleDrawable(ColorStateList.valueOf(effect), shape(color, 40), null);
    }

    private Button control(int res, int color, Runnable action) {
        Button button = new Button(context);
        button.setBackground(ripple(color));
        button.setAllCaps(false);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(9), dp(6), dp(9), dp(6));
        button.setGravity(Gravity.CENTER);
        button.setTextColor(color == SURFACE ? LIGHT : INK);
        button.setTextSize(15);
        button.setLetterSpacing(0);
        button.setText(res);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    Button button(int res, int color, Runnable action) {
        Button button = control(res, color, action);
        add(button, 7);
        return button;
    }

    void link(int res, Runnable action) {
        button(res, SURFACE, action);
    }

    void pinStop(Runnable stop) {
        body.setPadding(inset, dp(19), inset, dp(6));
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFadingEdgeLength(dp(6));
        // Follow a growing answer only while the reader is at the bottom.
        body.addOnLayoutChangeListener((view, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) -> {
            int height = scroll.getHeight();
            if (oldBottom > 0 && bottom > oldBottom
                    && scroll.getScrollY() + height >= oldBottom - dp(2)) {
                scroll.scrollTo(0, bottom - height);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(100), WRAP_CONTENT);
        params.setMargins(0, dp(3), 0, dp(13));
        column.addView(control(R.string.stop, PEACH, stop), params);
    }

    private CharSequence iconLabel(int icon, int size, int label) {
        Drawable drawable = context.getDrawable(icon);
        drawable.setBounds(0, 0, dp(size), dp(size));
        SpannableString result = new SpannableString("\uFFFC\u2002" + context.getString(label));
        result.setSpan(new ImageSpan(drawable, ImageSpan.ALIGN_CENTER), 0, 1,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }

    private void iconButton(LinearLayout row, int icon, int description, Runnable action) {
        ImageButton button = new ImageButton(context);
        button.setBackground(ripple(SURFACE));
        button.setImageResource(icon);
        button.setContentDescription(context.getText(description));
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (row.getChildCount() > 0) {
            params.setMarginStart(dp(7));
        }
        row.addView(button, params);
    }

    void home(int model, Runnable speak, Runnable type, Runnable menu) {
        Configuration config = context.getResources().getConfiguration();
        boolean compact = config.screenHeightDp < 188 || config.fontScale > 1.08f;
        TextClock clock = new TextClock(context);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setIncludeFontPadding(false);
        clock.setGravity(Gravity.CENTER);
        clock.setTextSize(12);
        clock.setTextColor(MUTED);
        add(clock, 0);
        TextView brand = text(iconLabel(R.drawable.ic_daymark, 22, R.string.app_name), 18, LIGHT, 4);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        brand.setContentDescription(context.getText(R.string.app_name));
        brand.setAccessibilityHeading(true);
        Button mic = button(R.string.speak, MINT, speak);
        mic.setText(iconLabel(R.drawable.ic_mic, 20, R.string.speak));
        mic.setContentDescription(context.getText(R.string.speak));
        LinearLayout row = new LinearLayout(context);
        row.setPadding(dp(6), 0, dp(6), 0);
        iconButton(row, R.drawable.ic_keyboard, R.string.type, type);
        iconButton(row, R.drawable.ic_tools, R.string.tools, menu);
        add(row, 7);
        if (!compact) {
            text(context.getString(R.string.on_watch, context.getString(model)), 12, MUTED, 7);
        }
    }
}
