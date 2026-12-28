package com.douai.module.analytics;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** User-saved reports have their own lifetime and are outside the configuration backup. */
public final class AnalyticsHistory {
    private AnalyticsHistory() { }

    public static class Header {
        public final String id, range, modelLabel;
        public final long generatedAt;

        private Header(String id, String range, long generatedAt, String modelLabel) {
            this.id = id;
            this.range = range;
            this.generatedAt = generatedAt;
            this.modelLabel = modelLabel;
        }
    }

    public static final class Entry extends Header {
        public final String document, text;
        public final List<String> titles;
        private final JSONObject feedback;

        private Entry(Header header, String document, String analysis, String ratings) {
            super(header.id, header.range, header.generatedAt, header.modelLabel);
            this.document = document;
            try {
                feedback = new JSONObject(ratings);
                JSONObject snapshot = new JSONObject(document);
                JSONObject totals = snapshot.getJSONObject("totals");
                JSONObject period = snapshot.optJSONObject("portraitEvidence");
                StringBuilder out = new StringBuilder();
                if (period != null && !period.optString("startDate").isEmpty() && !period.optString("endDate").isEmpty())
                    out.append(period.optString("startDate")).append(" — ").append(period.optString("endDate")).append('\n');
                out.append("刷到 ").append(totals.getLong("views")).append(" 次");
                if (totals.has("uniqueWorks")) out.append(" · 不同作品 ").append(totals.getLong("uniqueWorks")).append(" 件");
                if (totals.has("featureUses")) out.append(" · 功能触发 ").append(totals.getLong("featureUses")).append(" 次");
                List<String> labels = new ArrayList<>();
                JSONArray facts = snapshot.optJSONArray("selectedEvidence");
                if (facts != null) for (int index = 0; index < facts.length(); index++) {
                    JSONObject fact = facts.getJSONObject(index);
                    String title = fact.optString("title", fact.optString("id"));
                    String body = fact.optString("body");
                    labels.add(title);
                    if (!body.isEmpty() && !analysis.contains(body)) {
                        out.append("\n\n");
                        if (!body.startsWith(title)) out.append(title).append('\n');
                        out.append(body);
                    }
                }
                JSONArray charts = snapshot.optJSONArray("chartSources");
                if (labels.isEmpty() && charts != null) for (int i = 0; i < charts.length(); i++) {
                    switch (charts.optString(i)) {
                        case "overview": labels.add("浏览概览"); break;
                        case "trend": labels.add("浏览趋势"); break;
                        case "types": labels.add("作品类型"); break;
                        case "authors": labels.add("作者排行"); break;
                        case "topics": labels.add("话题排行"); break;
                        case "features": labels.add("模块功能"); break;
                        case "hours": labels.add("浏览时段"); break;
                    }
                }
                if (labels.isEmpty()) labels.add("浏览概览");
                titles = Collections.unmodifiableList(labels);
                if (!analysis.isEmpty()) out.append("\n\n").append(analysis);
                text = out.toString();
            } catch (JSONException failure) {
                throw new IllegalStateException("报告快照无法读取");
            }
        }

        public String rating(int index) { return feedback.optString(Integer.toString(index), ""); }

        public String selectedFeedback(List<Integer> selected) {
            List<String> lines = new ArrayList<>();
            for (int index = 0; index < titles.size(); index++) {
                if (selected.contains(index) && !rating(index).isEmpty())
                    lines.add(titles.get(index) + " · " + rating(index));
            }
            return String.join("\n", lines);
        }
    }

    private static File file(Context context) {
        return new File(context.getNoBackupFilesDir(), "douai-analytics/history.sqlite");
    }

    private static SQLiteDatabase open(Context context, boolean create) {
        File file = file(context);
        if (!create && !file.exists()) throw new IllegalStateException("找不到这份报告");
        return SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                create ? SQLiteDatabase.CREATE_IF_NECESSARY : SQLiteDatabase.OPEN_READWRITE,
                corrupt -> { throw new IllegalStateException("历史报告存储已损坏"); });
    }

    private static void secureDelete(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("PRAGMA secure_delete=ON", null)) {
            if (!cursor.moveToFirst() || cursor.getInt(0) != 1) throw new IllegalStateException("无法清理历史报告");
        }
    }

    public static synchronized Entry save(Context context, String document, String range, long generatedAt,
                                           String modelLabel, AnalyticsAiAnalysis.Result result) {
        Header header = new Header(UUID.randomUUID().toString(), range, generatedAt, modelLabel);
        String analysis = result == null || !result.hasAiText() ? "" : result.statusLabel() + "\n" + result.shareText();
        Entry entry = new Entry(header, document, analysis, "{}");
        File file = file(context);
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("无法创建历史报告目录");
        try (SQLiteDatabase db = open(context, true)) {
            db.execSQL("CREATE TABLE IF NOT EXISTS reports (id TEXT PRIMARY KEY, period TEXT NOT NULL, "
                    + "generated INTEGER NOT NULL, model TEXT NOT NULL, document TEXT NOT NULL, "
                    + "analysis TEXT NOT NULL, feedback TEXT NOT NULL DEFAULT '{}')");
            db.execSQL("INSERT INTO reports (id, period, generated, model, document, analysis) VALUES (?,?,?,?,?,?)",
                    new Object[]{entry.id, range, generatedAt, modelLabel, document, analysis});
        }
        return entry;
    }

    public static synchronized List<Header> list(Context context) {
        if (!file(context).exists()) return List.of();
        List<Header> rows = new ArrayList<>();
        try (SQLiteDatabase db = open(context, false);
             Cursor cursor = db.rawQuery("SELECT id, period, generated, model FROM reports ORDER BY generated DESC, rowid DESC", null)) {
            while (cursor.moveToNext()) rows.add(header(cursor));
        }
        return rows;
    }

    private static Header header(Cursor cursor) {
        return new Header(cursor.getString(0), cursor.getString(1), cursor.getLong(2), cursor.getString(3));
    }

    public static synchronized Entry read(Context context, String id) {
        try (SQLiteDatabase db = open(context, false)) { return read(db, id); }
    }

    private static Entry read(SQLiteDatabase db, String id) {
        try (Cursor cursor = db.rawQuery("SELECT id, period, generated, model, document, analysis, feedback "
                + "FROM reports WHERE id=?", new String[]{id})) {
            if (!cursor.moveToFirst()) throw new IllegalStateException("找不到这份报告");
            return new Entry(header(cursor), cursor.getString(4), cursor.getString(5), cursor.getString(6));
        }
    }

    public static synchronized Entry rate(Context context, String id, int index, String value) {
        try (SQLiteDatabase db = open(context, false)) {
            secureDelete(db);
            Entry entry = read(db, id);
            if (index < 0 || index >= entry.titles.size() || !List.of("", "符合", "部分符合", "不符合").contains(value))
                throw new IllegalArgumentException("反馈项无效");
            // Ordinals refer only to the immutable evidence order in this saved document.
            entry.feedback.put(Integer.toString(index), value.isEmpty() ? null : value);
            ContentValues patch = new ContentValues();
            patch.put("feedback", entry.feedback.toString());
            if (db.update("reports", patch, "id=?", new String[]{id}) != 1)
                throw new IllegalStateException("反馈未保存");
            return entry;
        } catch (JSONException failure) {
            throw new IllegalStateException("反馈未保存");
        }
    }

    public static synchronized void delete(Context context, String id) {
        try (SQLiteDatabase db = open(context, false)) {
            secureDelete(db);
            db.delete("reports", "id=?", new String[]{id});
        }
    }

    public static synchronized void clear(Context context) {
        File database = file(context);
        if (database.exists() && !SQLiteDatabase.deleteDatabase(database)) throw new IllegalStateException("无法清空历史报告");
    }
}
