package com.douai.module.feature;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.constraintlayout.widget.ConstraintLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class CommentAiSuggestionRowsTest {
    @Test public void fullWidthFollowupsLeaveTheNativeEndMarkerIntactWhenRebound() throws Exception {
        ConstraintLayout parent = new ConstraintLayout(RuntimeEnvironment.getApplication());
        TextView prefix = new TextView(parent.getContext()), query = new TextView(parent.getContext());
        TextView suffix = new TextView(parent.getContext());
        prefix.setText("已结束“");
        query.setText("上一轮");
        suffix.setText("”的回答");
        parent.addView(prefix); parent.addView(query); parent.addView(suffix);
        AtomicReference<String> clicked = new AtomicReference<>();
        CommentAiSuggestionRows.Row row = CommentAiSuggestionRows.render(parent, query,
                List.of("蓝调时刻怎么拍？", "怎么保留高光？"), clicked::set);
        ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) row.buttons.getLayoutParams();
        assertEquals(0, params.startToStart);
        assertEquals(0, params.endToEnd);
        assertEquals(0, params.topToTop);
        assertEquals(0, params.bottomToBottom);
        assertEquals(View.GONE, prefix.getVisibility());
        assertEquals(View.GONE, suffix.getVisibility());
        assertTrue(row.buttons.getChildAt(0).performClick());
        assertEquals("蓝调时刻怎么拍？", clicked.get());
        query.setText("下一轮");
        row.close();
        assertEquals(3, parent.getChildCount());
        assertEquals(View.VISIBLE, prefix.getVisibility());
        assertEquals(View.VISIBLE, suffix.getVisibility());
        assertEquals("下一轮", query.getText().toString());
        assertEquals(View.VISIBLE, query.getVisibility());
    }

    @Test public void ownedButtonsRestoreEveryHostChildWhenTheRowIsRecycled() throws Exception {
        FrameLayout parent = new FrameLayout(RuntimeEnvironment.getApplication());
        TextView source = new TextView(parent.getContext());
        source.setTextColor(0x80161823);
        parent.addView(source);
        View hidden = new View(parent.getContext());
        hidden.setVisibility(View.GONE);
        parent.addView(hidden);
        AtomicReference<String> clicked = new AtomicReference<>();
        CommentAiSuggestionRows.Row row = CommentAiSuggestionRows.render(parent, source,
                List.of("动作如何练习？", "配乐是什么？", "有哪些相似视频？"), clicked::set);
        assertEquals(View.GONE, source.getVisibility());
        LinearLayout buttons = row.buttons;
        assertEquals(3, buttons.getChildCount());
        assertTrue(buttons.getChildAt(1).performClick());
        assertEquals("配乐是什么？", clicked.get());
        assertEquals("android.widget.Button", buttons.getChildAt(1).getAccessibilityClassName());
        row.close();
        assertEquals(2, parent.getChildCount());
        assertEquals(View.VISIBLE, source.getVisibility());
        assertEquals(View.GONE, hidden.getVisibility());
        clicked.set(null);
        buttons.getChildAt(1).performClick();
        assertNull(clicked.get());
        row.close();
        assertEquals(2, parent.getChildCount());
    }
}
