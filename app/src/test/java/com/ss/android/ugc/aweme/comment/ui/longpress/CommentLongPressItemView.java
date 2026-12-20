package com.ss.android.ugc.aweme.comment.ui.longpress;

import android.content.Context;
import android.view.View;

public final class CommentLongPressItemView extends View {
    private final Object model;

    public CommentLongPressItemView(Context context, Object model) {
        super(context);
        this.model = model;
    }

    public Object getModel() {
        return model;
    }
}
