package com.douai.module.feature;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Accessed only by the serial playback I/O worker. The first episode is the explicit opt-in. */
final class MixProgressStore implements AutoCloseable {
    record Entry(MixEpisode episode, long position, long duration) {
        static Entry capture(MixEpisode episode, PlaybackPositionAccess.Snapshot snapshot) {
            if (snapshot == null || !episode.aid().equals(snapshot.aid) || snapshot.duration <= 0
                    || snapshot.millis < 0 || snapshot.millis > snapshot.duration) return new Entry(episode, -1, 0);
            return new Entry(episode, snapshot.millis, snapshot.duration);
        }

        long resumeAt() {
            return position >= 1000 && duration - position > 1000 && position < duration * .95 ? position : -1;
        }

        String label() {
            return "第 " + episode.number() + " 集" + (resumeAt() >= 0 ? " · " + PlaybackBookmarkStore.time(position) : "");
        }
    }

    private final File directory;
    private SQLiteDatabase database;
    private String loaded;

    MixProgressStore(File directory) { this.directory = directory; }

    private SQLiteDatabase open(String account, boolean create) {
        if (!PlaybackBookmarkStore.id(account)) throw new IllegalArgumentException("无法确认合集账号");
        if (account.equals(loaded)) return database;
        close();
        File file = new File(directory, account + ".mix.db");
        if (!create && !file.isFile()) return null;
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IllegalStateException("无法创建合集目录");
        database = SQLiteDatabase.openOrCreateDatabase(file, null);
        database.execSQL("CREATE TABLE IF NOT EXISTS watched(seq INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "mix TEXT NOT NULL, title TEXT NOT NULL, aid TEXT NOT NULL, episode INTEGER NOT NULL,"
                + "updated_to INTEGER NOT NULL, position INTEGER NOT NULL, duration INTEGER NOT NULL,"
                + "UNIQUE(mix,aid),UNIQUE(mix,episode))");
        loaded = account;
        return database;
    }

    boolean contains(String account, String mix) {
        SQLiteDatabase db = open(account, false);
        if (db == null) return false;
        try (Cursor cursor = db.rawQuery("SELECT 1 FROM watched WHERE mix=? LIMIT 1", new String[]{mix})) {
            return cursor.moveToFirst();
        }
    }

    boolean save(String account, Entry entry, boolean join, BooleanSupplier current) {
        if (!current.getAsBoolean()) return false;
        SQLiteDatabase db = open(account, join);
        if (db == null) return false;
        MixEpisode episode = entry.episode();
        db.beginTransaction();
        try {
            // A delayed progress event must not re-add a mix that the user just removed.
            if (contains(account, episode.mixId()) == join) return false;
            ContentValues values = new ContentValues();
            values.put("mix", episode.mixId());
            values.put("title", episode.name());
            values.put("aid", episode.aid());
            values.put("episode", episode.number());
            values.put("updated_to", episode.updatedTo());
            values.put("position", entry.position());
            values.put("duration", entry.duration());
            db.replaceOrThrow("watched", null, values);
            if (!current.getAsBoolean()) return false;
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    void remove(String account, String mix, BooleanSupplier current) {
        SQLiteDatabase db = open(account, false);
        if (db != null && current.getAsBoolean()) db.delete("watched", "mix=?", new String[]{mix});
    }

    List<Entry> list(String account, String mix) {
        SQLiteDatabase db = open(account, false);
        if (db == null) return List.of();
        String query = "SELECT mix,title,aid,episode,updated_to,position,duration FROM watched WHERE "
                + (mix == null ? "seq IN (SELECT max(seq) FROM watched GROUP BY mix) ORDER BY seq DESC"
                : "mix=? ORDER BY episode");
        ArrayList<Entry> entries = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(query, mix == null ? null : new String[]{mix})) {
            while (cursor.moveToNext()) {
                MixEpisode episode = new MixEpisode(cursor.getString(0), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3), cursor.getLong(4));
                entries.add(new Entry(episode, cursor.getLong(5), cursor.getLong(6)));
            }
        }
        return entries;
    }

    @Override public void close() {
        if (database != null) database.close();
        database = null;
        loaded = null;
    }
}
