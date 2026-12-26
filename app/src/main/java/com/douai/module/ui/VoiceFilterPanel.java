package com.douai.module.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.douai.module.config.BreezeSpeechSettings;
import com.douai.module.config.FishSpeechSettings;
import com.douai.module.config.SpeechSettings;
import com.douai.module.ui.miuix.MiuixSettingsViews;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Keeps filter rows attached while the selected values and their callbacks change. */
final class VoiceFilterPanel {
    private final LinearLayout form;
    private final Context context;
    private final boolean miuix, fish;
    private final BiConsumer<String, String> save;
    private final TextView status;
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private final Map<String, TextView> languages = new LinkedHashMap<>(), genders = new LinkedHashMap<>();
    private boolean personal;

    VoiceFilterPanel(LinearLayout form, boolean miuix, boolean fish, BiConsumer<String, String> save) {
        this.form = form;
        context = form.getContext();
        this.miuix = miuix;
        this.fish = fish;
        this.save = save;
        status = new TextView(context);
        status.setTag(fish ? "speech.fish.catalog.status" : "speech.breeze.catalog.status");
        status.setPadding(dp(12), dp(6), dp(12), dp(6));
        status.setTextSize(13);
    }

    void bind(SpeechSettings speech) {
        boolean self = fish && "self".equals(speech.fishSettings.voiceScope);
        if (languages.isEmpty() || personal != self) {
            personal = self;
            rows.clear();
            form.removeAllViews();
            form.addView(status);
            shortcuts(languages, "language", new String[]{"", "zh", "en", "ja", "ko"},
                    new String[]{"不限", "中文", "英语", "日语", "韩语"});
            if (!fish) shortcuts(genders, "gender", new String[]{"", "female", "male", "neutral"},
                    new String[]{"不限", "女声", "男声", "中性"});
        }
        if (fish) {
            bindSelection(languages, FishSpeechSettings.VOICE_LANGUAGE, speech.fishSettings.voiceLanguages, true);
        } else {
            BreezeSpeechSettings breeze = speech.breezeSettings;
            bindSelection(languages, BreezeSpeechSettings.VOICE_LANGUAGE,
                    breeze.voiceLanguage.isEmpty() ? List.of() : List.of(breeze.voiceLanguage), false);
            bindSelection(genders, BreezeSpeechSettings.VOICE_GENDER, breeze.voiceGenders, true);
        }
    }

    void status(String text) {
        status.setText(text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void shortcuts(Map<String, TextView> cells, String group, String[] values, String[] labels) {
        LinearLayout line = new LinearLayout(context);
        line.setBaselineAligned(false);
        line.setPadding(dp(6), dp(3), dp(6), dp(3));
        form.addView(line);
        for (int i = 0; i < values.length; i++) {
            TextView cell = new TextView(context);
            cell.setTag("voice.filter." + group + "." + (values[i].isEmpty() ? "all" : values[i]));
            cell.setText(labels[i]);
            cell.setTextSize(13);
            cell.setGravity(Gravity.CENTER);
            cell.setFocusable(true);
            cell.setMinHeight(dp(42));
            cell.setContentDescription(("language".equals(group) ? "音色语言，" : "音色性别，") + labels[i]);
            ModuleTheme.preserveColors(cell);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            params.setMargins(dp(2), 0, dp(2), 0);
            line.addView(cell, params);
            cells.put(values[i], cell);
        }
    }

    private void bindSelection(Map<String, TextView> cells, String key, List<String> selected, boolean multi) {
        boolean dark = ModuleTheme.isDark(context);
        cells.forEach((value, cell) -> {
            boolean active = value.isEmpty() ? selected.isEmpty() : selected.contains(value);
            cell.setSelected(active);
            cell.setTextColor(active ? (dark ? 0xffbad7ff : 0xff174faf) : dark ? 0xffeeeeee : 0xff333333);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(active ? (dark ? 0xff183b63 : 0xffe2efff) : dark ? 0xff353538 : 0xffefeff2);
            if (active) shape.setStroke(dp(1), dark ? 0xff72afff : 0xff3680ed);
            shape.setCornerRadius(dp(12));
            cell.setBackground(shape);
            cell.setOnClickListener(v -> {
                if (active && value.isEmpty()) return;
                if (!multi) {
                    save.accept(key, active ? "" : value);
                    return;
                }
                List<String> next = new ArrayList<>(selected);
                if (value.isEmpty()) next.clear();
                else if (!next.remove(value)) next.add(value);
                save.accept(key, new org.json.JSONArray(next).toString());
            });
        });
    }

    void option(String title, String value, Runnable action) {
        Row row = rows.get(title);
        if (row == null) {
            row = new Row(title, value);
            rows.put(title, row);
        }
        row.action = action;
        String label = value == null || value.isEmpty() ? "不限" : value;
        if (row.option != null) row.option.setValue(label);
        else row.detail.setText(label);
    }

    private final class Row {
        Runnable action;
        MiuixSettingsViews.Option option;
        TextView detail;
        Row(String title, String value) {
            if (miuix) {
                option = new MiuixSettingsViews.Option(context, title, "", value, true, () -> action.run());
                form.addView(option.getView());
            } else {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setTag("settings.option." + title);
                TextView label = new TextView(context);
                label.setText(title);
                label.setTextSize(15);
                row.addView(label);
                detail = new TextView(context);
                detail.setTag("settings.value." + title);
                detail.setMaxLines(3);
                row.addView(detail);
                row.setOnClickListener(v -> action.run());
                form.addView(row);
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
