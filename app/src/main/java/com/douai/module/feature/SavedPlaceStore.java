package com.douai.module.feature;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Each account owns a private database. A repeated save keeps notes and one link per work. */
final class SavedPlaceStore implements AutoCloseable {
    record Item(String id, String name, String city, String district, String address, String note, int count) { }
    record Source(String aid, String title) { }

    private final File file;
    private SQLiteDatabase db;

    SavedPlaceStore(File directory, String account) {
        if (!PlaybackBookmarkStore.id(account)) throw new IllegalArgumentException("无法确认地点账号");
        file = new File(directory, account + ".places.db");
    }

    private SQLiteDatabase open() {
        if (db != null) return db;
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IllegalStateException("无法创建想去清单目录");
        db = SQLiteDatabase.openOrCreateDatabase(file, null);
        db.execSQL("CREATE TABLE IF NOT EXISTS places(poi TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL,"
                + "city TEXT NOT NULL, district TEXT NOT NULL, address TEXT NOT NULL, note TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS works(seq INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "poi TEXT NOT NULL, aid TEXT NOT NULL, title TEXT NOT NULL, UNIQUE(poi,aid))");
        return db;
    }

    private boolean change(BooleanSupplier current, Runnable write) {
        if (!current.getAsBoolean()) return false;
        open().beginTransaction();
        try {
            write.run();
            if (!current.getAsBoolean()) return false;
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    boolean save(SavedPlaces.Place place, BooleanSupplier current) {
        return change(current, () -> {
            ContentValues data = new ContentValues();
            data.put("poi", place.poiId());
            data.put("name", place.name());
            data.put("city", place.city());
            data.put("district", place.district());
            data.put("address", place.address());
            try (Cursor old = db.rawQuery("SELECT city,district,address FROM places WHERE poi=?",
                    new String[]{place.poiId()})) {
                if (!old.moveToFirst()) {
                    db.insertOrThrow("places", null, data);
                } else {
                    // A later work can carry only a name. Never combine an old street with a new city.
                    if (compatible(place.city(), old.getString(0)) && compatible(place.district(), old.getString(1))) {
                        if (place.city().isEmpty()) data.remove("city");
                        if (place.district().isEmpty()) data.remove("district");
                        if (place.address().isEmpty()) data.remove("address");
                    }
                    db.update("places", data, "poi=?", new String[]{place.poiId()});
                }
            }
            ContentValues source = new ContentValues();
            source.put("poi", place.poiId());
            source.put("aid", place.aid());
            source.put("title", place.title());
            db.replaceOrThrow("works", null, source);
        });
    }

    private static boolean compatible(String first, String second) {
        return first.isEmpty() || second.isEmpty() || first.equals(second);
    }

    List<Item> list() {
        if (!file.isFile()) return List.of();
        List<Item> result = new ArrayList<>();
        try (Cursor cursor = open().rawQuery("SELECT p.poi,p.name,p.city,p.district,p.address,p.note,count(*)"
                + " FROM places p JOIN works w ON p.poi=w.poi GROUP BY p.poi ORDER BY max(w.seq) DESC", null)) {
            while (cursor.moveToNext()) {
                result.add(new Item(cursor.getString(0), cursor.getString(1), cursor.getString(2),
                        cursor.getString(3), cursor.getString(4), cursor.getString(5), cursor.getInt(6)));
            }
        }
        return result;
    }

    List<Source> sources(String id) {
        if (!file.isFile()) return List.of();
        List<Source> result = new ArrayList<>();
        try (Cursor cursor = open().rawQuery("SELECT aid,title FROM works WHERE poi=? ORDER BY seq DESC",
                new String[]{id})) {
            while (cursor.moveToNext()) result.add(new Source(cursor.getString(0), cursor.getString(1)));
        }
        return result;
    }

    boolean note(String id, String note, BooleanSupplier current) {
        return change(current, () -> {
            ContentValues values = new ContentValues();
            values.put("note", note);
            if (db.update("places", values, "poi=?", new String[]{id}) != 1)
                throw new IllegalStateException("地点已移除");
        });
    }

    boolean delete(String id, BooleanSupplier current) {
        return change(current, () -> {
            db.delete("works", "poi=?", new String[]{id});
            db.delete("places", "poi=?", new String[]{id});
        });
    }

    @Override public void close() {
        if (db != null) db.close();
        db = null;
    }
}
