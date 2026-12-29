package com.douai.module.feature;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DisplayedCommentTranslationTest {
    enum Phase {
        NONE, NOT_TRANSLATE, TRANSLATING, TRANSLATED_SHOW, TRANSLATED_HIDE, TRANSLATE_ERROR;
        @Override public String toString() { return "TRANSLATED_SHOW"; }
    }

    static final class NativeRow {
        final Object a = new Object();
        NativeTranslation m = new NativeTranslation();
    }
    static final class NativeTranslation {
        Phase translateStatus = Phase.NONE;
        String text, truncatedText;
        Boolean isFolded;
        public void LJIILL(Phase phase) { translateStatus = phase; }
        public void LJIILIIL(String value) { text = value; }
        public void LJIIIZ(Boolean folded) { isFolded = folded; }
        public void LJIILLIIL(String prefix) { truncatedText = prefix; }
    }
    static final class KmpRow {
        final Object o = new Object();
        boolean u, z;
        KmpContent e = new KmpContent();
    }
    static final class KmpContent {
        Phase LJIIL = Phase.NONE;
        String LJIILIIL;
        Boolean LJIILLIIL;
    }

    @Test public void bothLayoutsRequireTheActualCommentAndShownEnumEvenWhenCachedTextRemains() {
        for (boolean modern : List.of(false, true)) {
            NativeRow row = new NativeRow();
            KmpRow kmp = new KmpRow();
            kmp.e.LJIILLIIL = false;
            row.m.text = kmp.e.LJIILIIL = "译文";
            for (Phase phase : Phase.values()) {
                row.m.translateStatus = kmp.e.LJIIL = phase;
                String expected = phase == Phase.TRANSLATED_SHOW ? "译文" : "";
                assertEquals(expected, DisplayedCommentTranslation.read(row, row.a, false, modern));
                assertEquals(expected, DisplayedCommentTranslation.read(kmp, kmp.o, true, modern));
                assertEquals("", DisplayedCommentTranslation.read(row, new Object(), false, modern));
                assertEquals("", DisplayedCommentTranslation.read(kmp, new Object(), true, modern));
            }
            row.m.translateStatus = kmp.e.LJIIL = Phase.TRANSLATED_SHOW;
            row.m.text = kmp.e.LJIILIIL = "  \n";
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
            assertEquals("", DisplayedCommentTranslation.read(kmp, kmp.o, true, modern));
            row.m = null;
            kmp.e = null;
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
            assertEquals("", DisplayedCommentTranslation.read(kmp, kmp.o, true, modern));
            assertEquals("", DisplayedCommentTranslation.read(null, null, true, modern));
        }
    }

    @Test public void allFourNativeMutationsUseTheBuildSpecificStateAndExactSetter() throws Exception {
        for (boolean modern : List.of(false, true)) {
            Map<String, Class<?>> types = Map.of(modern ? "X.0cJd" : "X.0fMT", NativeTranslation.class,
                    modern ? "X.0cKF" : "X.0fN1", Phase.class);
            LoadedCommentSearchHook.Types resolver = name -> {
                if (!types.containsKey(name)) throw new ClassNotFoundException(name);
                return types.get(name);
            };
            List<Method> mutations = DisplayedCommentTranslation.nativeMutations(resolver, modern);
            assertEquals(4, mutations.size());
            assertThrows(ClassNotFoundException.class, () -> DisplayedCommentTranslation.nativeMutations(resolver, !modern));
            NativeRow row = new NativeRow();
            mutations.get(1).invoke(row.m, "阳光下的海面");
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(0).invoke(row.m, Phase.TRANSLATED_SHOW);
            assertEquals("阳光下的海面", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(2).invoke(row.m, true);
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(3).invoke(row.m, "阳光... 展开");
            assertEquals("阳光", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(3).invoke(row.m, "上一条... 展开");
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(2).invoke(row.m, false);
            assertEquals("阳光下的海面", DisplayedCommentTranslation.read(row, row.a, false, modern));
            mutations.get(0).invoke(row.m, Phase.TRANSLATED_HIDE);
            assertEquals("", DisplayedCommentTranslation.read(row, row.a, false, modern));
        }
    }

    @Test public void kmpReadsReplacementStatesAndSkipsHiddenRowsOrCollapsedTranslations() {
        for (boolean modern : List.of(false, true)) {
            KmpRow row = new KmpRow();
            row.e.LJIIL = Phase.TRANSLATED_SHOW;
            row.e.LJIILIIL = "已显示";
            row.u = true;
            assertEquals("", DisplayedCommentTranslation.read(row, row.o, true, modern));
            row.u = false;
            row.z = true;
            assertEquals("", DisplayedCommentTranslation.read(row, row.o, true, modern));
            row.z = false;
            row.e.LJIILLIIL = null;
            assertEquals("", DisplayedCommentTranslation.read(row, row.o, true, modern));
            row.e.LJIILLIIL = true;
            assertEquals("", DisplayedCommentTranslation.read(row, row.o, true, modern));
            row.e.LJIILLIIL = false;
            assertEquals("已显示", DisplayedCommentTranslation.read(row, row.o, true, modern));
            row.e = new KmpContent();
            row.e.LJIIL = Phase.TRANSLATED_HIDE;
            row.e.LJIILIIL = "已显示";
            assertEquals("", DisplayedCommentTranslation.read(row, row.o, true, modern));
        }
    }
}
