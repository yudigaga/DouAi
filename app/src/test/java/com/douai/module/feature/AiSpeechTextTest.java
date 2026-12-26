package com.douai.module.feature;

import com.douai.module.config.LocalOptions;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Map;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class AiSpeechTextTest {
    @Test public void keepsEveryParagraphIncludingNaturalPunctuationAndNumbers() {
        String text = "“别急”，他说……真的？\n第 2 段：2026-12-26 08:30，温度 -3.5℃，折扣 20%。\n"
                + "C++、C#、A/B、3+4=7、¥12.50、3×5、10~20 公里，原样保留！";
        assertEquals(text, AiSpeechText.clean(text));
        assertEquals(text.repeat(24), AiSpeechText.clean(text.repeat(24)));
    }

    @Test public void removesEmojiClustersWithoutLosingDigitsOrJoiningWords() {
        assertEquals("第一段。\n第二段！", AiSpeechText.clean("第一段。👍🏽\n第二段！👩🏽‍💻❤️‍🔥🇨🇳"));
        assertEquals("第1条，2件事", AiSpeechText.clean("✨第1️⃣条，2件事★"));
        assertEquals("hello world，12 34", AiSpeechText.clean("hello🙂world，12💡34"));
        assertEquals("你好", AiSpeechText.clean("你👨‍👩‍👧‍👦好"));
    }

    @Test public void retainsQuotedTextPronunciationTagsAndNonLatinScripts() {
        String text = "<|speaker:0|>[轻声]今天（周日）见，𠮷野家，cafe\u0301，مرحبا，こんにちは。";
        assertEquals(text, AiSpeechText.clean(text));
        assertEquals("好消息！[周五]见。", AiSpeechText.clean("**好消息**！[捂脸][周五]见。[比心]"));
        assertEquals("这句话保留。", AiSpeechText.clean("♫这句话保留。☆"));
    }

    @Test public void unpronounceableReplyHasNoSynthesisInput() {
        for (String text : new String[]{"👍🏾🎉", "[笑哭] [捂脸]", "⭐️…！？", " \n♫ ★", "🏳️‍🌈", "💡\u200D"}) {
            assertEquals("", AiSpeechText.clean(text));
        }
    }

    @Test public void voiceDefaultDoesNotOverrideAnExplicitPrompt() {
        assertEquals("自然地回复对方，只输出回复正文。",
                new LocalOptions(Map.of(LocalOptions.REPLY_VOICE, true)).replyPrompt());
        assertEquals("自然简洁地回复对方，只输出回复正文。", new LocalOptions(Map.of()).replyPrompt());
        assertEquals("请只说一句。", new LocalOptions(Map.of(
                LocalOptions.REPLY_VOICE, true, "reply_prompt", "请只说一句。")).replyPrompt());
    }
}
