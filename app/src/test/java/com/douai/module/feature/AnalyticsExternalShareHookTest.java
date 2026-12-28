package com.douai.module.feature;

import android.os.Bundle;
import com.douai.module.analytics.LocalAnalytics;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class AnalyticsExternalShareHookTest {
    static class Click {
        int $t;
        Model l1 = new Model();
        Presenter l0 = new Presenter();
        Click() { l0.model = l1; }
    }
    static class Presenter { Model model; }
    static class Work { String aid = "original-work"; }
    static class Package {
        String itemType = "aweme";
        Bundle extras = new Bundle();
        Package() {
            extras.putString("aid","original-work");
            extras.putString("item_id_string","original-work");
        }
    }
    public static class Context {
        Work work = new Work();
        public Work LJIIIZ() { return work; }
    }
    public static class Key {
        String value = "weixin";
        public String getValue() { return value; }
    }
    public static class Model {
        Context q = new Context();
        Key key = new Key();
        Package data = new Package();
        public Key LJIIIIZZ() { return key; }
        public Package LJJ() { return data; }
    }
    private final Click click = new Click();
    private LocalAnalytics store;

    @Before public void setup() {
        store = LocalAnalytics.get(RuntimeEnvironment.getApplication());
        store.clear();
        store.setEnabled(true);
        store.reactionAvailable("share_out");
        String visit = store.beginVisit(store.generation(), "original-work","short_video", "author-id",
                "作者", List.of("摄影"), false, 34000, "manual");
        store.finishVisit(visit, 0, "window_covered");
    }

    @After public void close() { store.close(); }
    private void choose() {
        AnalyticsExternalShareHook.observe(store,click,Presenter.class,Model.class,Context.class,Key.class);
    }
    private String report() { return String.join("\n", store.snapshot(7).portrait.evidence.behavior.reactionDetails); }

    @Test public void onlyWhitelistedWorksCountAndOnlyAsIntents() {
        click.l1.key.value="im"; choose();
        click.l1.key.value="report"; choose();
        assertFalse(report().contains("微信好友"));
        for (String key : List.of("weixin","weixin_moments","qq","qzone","weibo","copy","token")) {
            click.l1.key.value = key;
            choose();
        }
        String text = report();
        for (String title : List.of("微信好友","朋友圈","QQ 好友","QQ 空间","微博","复制链接","复制口令"))
            assertTrue(text, text.contains(title + " · 手动 1"));
        assertFalse(text.contains("站内分享成功次数"));
        assertTrue(store.snapshot(7).portrait.evidence.actionRates.stream().noneMatch(r -> r.action.contains("share")));
    }

    @Test public void stalePanelOtherMediaAndConflictingIdsCannotSupplyAnIntent() {
        click.$t = 3; choose(); click.$t = 0;
        click.l0.model = new Model(); choose(); click.l0.model = click.l1;
        click.l1.data.itemType = "music"; choose(); click.l1.data.itemType = "aweme";
        click.l1.data.extras.putString("item_id_string", "parent"); choose();
        click.l1.data.extras.putString("item_id_string", "original-work");
        click.l1.q.work.aid = "different"; choose();
        click.l1.q.work.aid = "original-work";
        store.beginVisit(store.generation(),"next","image",null,"",List.of(),false,0,"manual");
        choose();
        assertFalse(report().contains("微信好友"));
    }
}
