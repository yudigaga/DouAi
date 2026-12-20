package com.douai.module.feature;

import android.content.Context;
import android.content.SharedPreferences;

import com.douai.module.config.AiModelConfig;

import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Host-local model call counters. No message, request metadata or service credentials are stored. */
public final class ModelUsageStore {
    private static final String FILE = "douai_model_usage";
    private static final String ROW = "row.";
    private static final String PRICE = "price.";
    private static final int MAX_ROWS = 160;
    private static final Object LOCK = new Object();
    private static volatile ModelUsageStore active;
    private static long generation;

    private final SharedPreferences preferences;

    public ModelUsageStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static void initialize(Context context) {
        try { active = new ModelUsageStore(context); }
        catch (IllegalStateException | SecurityException unavailable) { active = null; }
    }

    static Attempt start(AiModelConfig model, String feature) {
        ModelUsageStore store = active;
        if (store == null) return new Attempt(null, "", "", "", 0);
        String id = safeLabel(model.id, model.apiKey);
        String name = safeLabel(model.modelName, model.apiKey);
        synchronized (LOCK) {
            return new Attempt(store, id, name, feature, generation);
        }
    }

    private static String safeLabel(String value, String credential) {
        if (!credential.isEmpty() && (value.equals(credential)
                || credential.length() >= 8 && value.contains(credential))) return "隐藏";
        return value.substring(0, Math.min(128, value.length()));
    }

    static final class Attempt {
        final ModelTokenUsage tokens = new ModelTokenUsage();
        private final ModelUsageStore store;
        private final String profile;
        private final String model;
        private final String feature;
        private final long epoch;
        private final long started = System.nanoTime();
        private boolean finished;

        Attempt(ModelUsageStore store, String profile, String model, String feature, long epoch) {
            this.store = store;
            this.profile = profile;
            this.model = model;
            this.feature = feature;
            this.epoch = epoch;
        }

        void finish(boolean success) {
            synchronized (LOCK) {
                if (finished) return;
                finished = true;
                if (store == null || epoch != generation) return;
                try {
                    store.record(profile, model, feature, tokens.snapshot(), success,
                            java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                } catch (IllegalStateException | SecurityException unavailable) {
                    // Usage storage must never prevent a completed model response from returning.
                }
            }
        }
    }

    public record Row(String profile, String model, String feature, long count, long failures, long elapsedMillis,
                      long input, long inputReported, long output, long outputReported, long updatedAt) { }

    public record Price(String currency, BigDecimal inputPerMillion, BigDecimal outputPerMillion) {
        public BigDecimal estimate(Row row) {
            if (row.inputReported() != row.count() || row.outputReported() != row.count()) return null;
            return inputPerMillion.multiply(BigDecimal.valueOf(row.input()))
                    .add(outputPerMillion.multiply(BigDecimal.valueOf(row.output()))).movePointLeft(6);
        }
    }

    public List<Row> rows() {
        synchronized (LOCK) {
            List<Row> rows = new ArrayList<>();
            for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                if (!entry.getKey().startsWith(ROW)) continue;
                Row row = decode(entry.getValue());
                if (row != null) rows.add(row);
            }
            rows.sort(Comparator.comparingLong(Row::updatedAt).reversed());
            return rows;
        }
    }

    public void clear() {
        synchronized (LOCK) {
            generation++;
            SharedPreferences.Editor editor = preferences.edit();
            for (String key : preferences.getAll().keySet()) if (key.startsWith(ROW)) editor.remove(key);
            editor.apply();
        }
    }

    public Price price(Row row) {
        String raw = preferences.getString(priceKey(row.profile(), row.model()), "");
        try {
            JSONObject json = new JSONObject(raw);
            return new Price(json.getString("currency"), new BigDecimal(json.getString("input")),
                    new BigDecimal(json.getString("output")));
        } catch (JSONException | NumberFormatException invalid) {
            return null;
        }
    }

    public void savePrice(Row row, String currency, String input, String output) {
        String key = priceKey(row.profile(), row.model());
        if (currency.isEmpty() && input.isEmpty() && output.isEmpty()) {
            preferences.edit().remove(key).apply();
            return;
        }
        if (!currency.matches("[A-Z]{3}") || !input.matches("[0-9]{1,8}(\\.[0-9]{1,8})?")
                || !output.matches("[0-9]{1,8}(\\.[0-9]{1,8})?")) {
            throw new IllegalArgumentException("填写三位货币代码和两项每百万 Token 单价，或全部留空。");
        }
        java.util.Currency.getInstance(currency);
        try {
            preferences.edit().putString(key, new JSONObject().put("currency", currency)
                    .put("input", input).put("output", output).toString()).apply();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void record(String profile, String model, String feature, ModelTokenUsage.Counts tokens,
                        boolean success, long elapsedMillis) {
        String key = ROW + keyFor(profile, model, feature);
        Object raw = preferences.getAll().get(key);
        Row before = decode(raw);
        if (before == null) before = new Row(profile, model, feature, 0, 0, 0, 0, 0, 0, 0, 0);
        JSONObject json = new JSONObject();
        try {
            json.put("profile", profile).put("model", model).put("feature", feature)
                    .put("count", next(before.count(), 1)).put("failures", next(before.failures(), success ? 0 : 1))
                    .put("elapsed", next(before.elapsedMillis(), elapsedMillis))
                    .put("in", next(before.input(), Math.max(0, tokens.input())))
                    .put("in_reported", next(before.inputReported(), tokens.input() < 0 ? 0 : 1))
                    .put("out", next(before.output(), Math.max(0, tokens.output())))
                    .put("out_reported", next(before.outputReported(), tokens.output() < 0 ? 0 : 1))
                    .put("updated", System.currentTimeMillis());
        } catch (JSONException impossible) {
            return;
        }
        SharedPreferences.Editor editor = preferences.edit().putString(key, json.toString());
        if (raw == null) {
            List<Row> rows = rows();
            for (int i = MAX_ROWS - 1; i < rows.size(); i++) {
                Row old = rows.get(i);
                editor.remove(ROW + keyFor(old.profile(), old.model(), old.feature()));
            }
        }
        editor.apply();
    }

    private static Row decode(Object encoded) {
        if (!(encoded instanceof String)) return null;
        try {
            JSONObject j = new JSONObject((String) encoded);
            long count = j.getLong("count");
            if (count <= 0) return null;
            return new Row(j.getString("profile"), j.getString("model"), j.getString("feature"), count,
                    j.getLong("failures"), j.getLong("elapsed"), j.getLong("in"), j.getLong("in_reported"),
                    j.getLong("out"), j.getLong("out_reported"), j.getLong("updated"));
        } catch (JSONException invalid) {
            return null;
        }
    }

    private static long next(long a, long b) { return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b; }

    private static String priceKey(String profile, String model) { return PRICE + keyFor(profile, model, ""); }

    private static String keyFor(String profile, String model, String feature) {
        return new org.json.JSONArray().put(profile).put(model).put(feature).toString();
    }
}
