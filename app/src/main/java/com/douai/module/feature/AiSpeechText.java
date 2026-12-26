package com.douai.module.feature;

import android.icu.lang.UCharacter;
import android.icu.lang.UProperty;

import java.util.regex.Pattern;

/** Only the synthesis copy is cleaned. History and text fallback use the model's original words. */
final class AiSpeechText {
    private static final Pattern DECORATION = Pattern.compile(
            "\\[(?:捂脸|笑哭|比心|呲牙|偷笑|泪奔|流泪|害羞|捂脸哭|鼓掌|抱拳|爱心|玫瑰|赞|大笑|狗头|调皮|尬笑|亲亲|可爱)\\]"
                    + "|\\*{2,}|~~");

    private AiSpeechText() {}

    static String clean(String text) {
        String source = DECORATION.matcher(text).replaceAll("\u200B");
        StringBuilder spoken = new StringBuilder(source.length());
        boolean readable = false;
        boolean gap = false;
        for (int i = 0; i < source.length();) {
            int cp = source.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (Character.isLetterOrDigit(cp) || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER) {
                readable = true;
            } else if (silent(cp)) {
                gap = true;
                continue;
            }
            if (gap && spoken.length() > 0 && wordPart(cp) && wordPart(spoken.codePointBefore(spoken.length()))) {
                spoken.append(' ');
            }
            gap = false;
            spoken.appendCodePoint(cp);
        }
        return readable ? spoken.toString().trim() : "";
    }

    private static boolean wordPart(int cp) {
        return Character.isLetterOrDigit(cp) && Character.UnicodeScript.of(cp) != Character.UnicodeScript.HAN;
    }

    private static boolean silent(int cp) {
        // * and # are also emoji bases. Keep them in formulas and names.
        if (cp < 128) return cp == 0x60 || Character.isISOControl(cp) && !Character.isWhitespace(cp);
        if (cp == 0x200D || cp == 0x200B || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3
                || cp >= 0xE0020 && cp <= 0xE007F || cp >= 0x1F300 && cp <= 0x1FAFF) return true;
        if (cp == 0x2022 || cp == 0x2605 || cp == 0x2606 || cp >= 0x2669 && cp <= 0x266F
                || cp >= 0x25A0 && cp <= 0x25FF) return true;
        return UCharacter.hasBinaryProperty(cp, UProperty.EMOJI);
    }
}
