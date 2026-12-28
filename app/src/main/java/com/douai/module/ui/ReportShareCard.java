package com.douai.module.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.PortraitSnapshot;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Fixed 540 × 700 logical body. Only numeric data and canonical dates reach the canvas. */
@android.annotation.SuppressLint("ViewConstructor") // Rendered offscreen from a required report snapshot.
final class ReportShareCard extends View {
    static final int NAVY = 0xFF14243B;
    private static final int CORAL = 0xFFFF986B, BLUE = 0xFF9EC7FF, WHITE = 0xFFF7F9FE;
    private static final int MUTED = 0xFFBDCCE2, DARK = 0xFF435B77;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String period, peakLabel, unit;
    private final long views, works, triggers;
    private final int browseDays, activeDays, step, peak;
    private final long[] counts;
    private final boolean hourly, features, gaps;
    private final LocalDate start, end;

    ReportShareCard(Context context, AnalyticsSnapshot data, int days, long generatedAt) {
        super(context);
        setTag(ReportPresentation.Kind.CARD);
        start = ReportPresentation.start(data, days, generatedAt);
        end = ReportPresentation.end(data, generatedAt);
        period = start.equals(end) ? start.toString() : start + "  —  " + end;
        views = data.totalViews;
        works = data.uniqueWorks;
        activeDays = data.activeDays;
        triggers = data.totalFeatureUses;
        browseDays = data.portrait.days.isEmpty()
                ? (int) data.trend.stream().filter(b -> b.count > 0).count() : data.portrait.browseDays;
        features = views == 0 && triggers > 0;
        hourly = !features && (browseDays <= 1 || start.equals(end));
        long length = ChronoUnit.DAYS.between(start, end) + 1;
        step = length > 90 ? 7 : 1;
        if (hourly) counts = data.hours.clone();
        else {
            counts = new long[(int) ((length + step - 1) / step)];
            if (features) {
                for (PortraitSnapshot.Day day : data.portrait.days) {
                    LocalDate date = LocalDate.parse(day.date);
                    if (!date.isBefore(start) && !date.isAfter(end))
                        counts[(int) (ChronoUnit.DAYS.between(start, date) / step)] += day.features;
                }
            } else {
                for (int i = 0; i < Math.min(counts.length, data.trend.size()); i++) counts[i] = data.trend.get(i).count;
            }
        }
        int highest = -1;
        for (int i = 0; i < counts.length; i++)
            if (counts[i] > 0 && (highest < 0 || counts[i] > counts[highest])) highest = i;
        peak = highest;
        unit = hourly ? "每小时" : step == 1 ? "每日" : "每 7 天";
        peakLabel = peak < 0 ? "暂无记录" : axis(peak) + "  ·  " + number(counts[peak]) + " 次";
        gaps = data.portrait.queueDropped > 0 || (features ? data.activeDays : browseDays) < length;
        setContentDescription(period + "，浏览 " + views + " 次，不同作品 " + works + " 部，" + unit + "峰值 " + peakLabel);
    }

    private String axis(int index) {
        if (hourly) return String.format(Locale.ROOT, "%02d:00", index);
        LocalDate first = start.plusDays((long) index * step);
        LocalDate last = first.plusDays(step - 1);
        if (last.isAfter(end)) last = end;
        DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("MM/dd", Locale.ROOT);
        return first.format(shortDate) + (first.equals(last) ? "" : "–" + last.format(shortDate));
    }

    @Override protected void onMeasure(int width, int height) {
        setMeasuredDimension(MeasureSpec.getSize(width), 700);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(NAVY);
        paint.setColor(CORAL);
        canvas.drawRoundRect(32, 35, 44, 47, 6, 6, paint);
        label(canvas, "我的浏览记录", 54, 49, 21, WHITE, 174, true);
        label(canvas, period, 229, 48, 17, MUTED, 279, false, Paint.Align.RIGHT);
        rule(canvas, 32, 71, 508, 0xFF364C67);
        label(canvas, features ? "模块功能触发" : "刷到作品", 32, 122, 19, BLUE, 360, false);
        float extent = label(canvas, number(features ? triggers : views), 28, 218, 96, WHITE, 416, true);
        label(canvas, "次", 40 + extent, 215, 25, CORAL, 48, false);
        value(canvas, 32, "不同作品", works, "部");
        value(canvas, 196, "浏览日", browseDays, "天");
        value(canvas, 360, features ? "活跃日" : "模块功能触发", features ? activeDays : triggers, features ? "天" : "次");
        paint.setColor(WHITE);
        canvas.drawRoundRect(24, 341, 516, 606, 20, 20, paint);
        label(canvas, unit + (features ? "功能触发" : "浏览次数"), 44, 379, 18, NAVY, 184, true);
        label(canvas, "峰值  " + peakLabel, 233, 379, 16, DARK, 261, false, Paint.Align.RIGHT);
        chart(canvas);
        label(canvas, gaps ? "仅统计有记录的时段，空白可能来自采集缺口。" : "仅统计本机保留的记录，未开启期间没有补录。",
                32, 647, 16, MUTED, 476, false);
        label(canvas, features ? "功能触发按已接入的入口计数。" : "再次刷到会重复计数，浏览次数不代表观看时长。",
                32, 675, 16, MUTED, 476, false);
    }

    private void value(Canvas canvas, float x, String title, long count, String unit) {
        label(canvas, title, x, 269, 16, MUTED, 146, false);
        label(canvas, number(count) + " " + unit, x, 307, 28, WHITE, 147, true);
    }

    private void chart(Canvas canvas) {
        if (peak < 0) {
            label(canvas, "当前范围内没有可绘制的记录", 44, 490, 17, DARK, 450, false);
            return;
        }
        long maximum = counts[peak];
        float left = 83, width = 411, base = 555, height = 137;
        for (int i = 0; i <= 2; i++) {
            if (i == 1 && maximum % 2 != 0) continue;
            float y = base - height * i / 2;
            rule(canvas, left, y, left + width, 0xFFDCE5F0);
            label(canvas, number(i == 2 ? maximum : i * (maximum / 2)), 37, y + 5, 13, DARK, 36, false, Paint.Align.RIGHT);
        }
        float slot = width / counts.length;
        float bar = Math.min(42, slot * .72f);
        for (int i = 0; i < counts.length; i++) {
            float x = left + (i + .5f) * slot;
            if (counts[i] > 0) {
                paint.setColor(counts[i] == maximum ? 0xFFE16A3E : 0xFF467CAD);
                canvas.drawRoundRect(x - bar / 2, base - Math.max(2, height * counts[i] / maximum),
                        x + bar / 2, base, Math.min(5, bar / 3), Math.min(5, bar / 3), paint);
            }
        }
        label(canvas, axis(0), left, 582, 13, DARK, 130, false);
        if (counts.length > 4) label(canvas, axis(counts.length / 2), left + width / 2 - 65, 582, 13, DARK, 130, false, Paint.Align.CENTER);
        if (counts.length > 1) label(canvas, axis(counts.length - 1), left + width - 130, 582, 13, DARK, 130, false, Paint.Align.RIGHT);
    }

    private void rule(Canvas canvas, float left, float y, float right, int color) {
        paint.setColor(color);
        canvas.drawRect(left, y, right, y + 1, paint);
    }

    private float label(Canvas c, String text, float x, float y, float size, int ink, float width, boolean bold) {
        return label(c, text, x, y, size, ink, width, bold, Paint.Align.LEFT);
    }

    private float label(Canvas c, String text, float x, float y, float size, int ink, float width, boolean bold, Paint.Align align) {
        paint.setColor(ink);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextAlign(align);
        paint.setTextSize(size);
        float length = paint.measureText(text);
        if (length > width) paint.setTextSize(size * width / length);
        c.drawText(text, x + (align == Paint.Align.RIGHT ? width : align == Paint.Align.CENTER ? width / 2 : 0), y, paint);
        return paint.measureText(text);
    }

    private static String number(long value) { return String.format(Locale.US, "%,d", value); }
}
