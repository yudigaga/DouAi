package com.ss.android.ugc.aweme.im.widget;

import android.content.Context;
import android.text.StaticLayout;
import android.view.View;

/** Fixture matching the original 41.3 session-row text widget. */
public final class IMLightTextView extends View {
    private CharSequence text = "";
    private boolean useBoringLayout;
    private boolean metricsInitialized;

    public IMLightTextView(Context context) { super(context); }

    public void LIZJ(CharSequence text, Integer width, StaticLayout layout) {
        if (width != null || layout != null) throw new IllegalArgumentException("Expected native self-measurement");
        if (android.text.TextUtils.equals(this.text, text)) return;
        this.text = text;
        if (useBoringLayout) metricsInitialized = true;
    }

    public CharSequence getText() { return text; }

    public void setUseBoringLayout(boolean enabled) { useBoringLayout = enabled; }

    @Override protected void onMeasure(int width, int height) {
        if (useBoringLayout && !metricsInitialized) throw new NullPointerException("Boring layout metrics");
        super.onMeasure(width, height);
    }
}
