package mcassistant.probe;

import mcassistant.core.Redactor;

/** 敏感内容识别与遮盖。 */
public final class RedactorGroupTests {
    private RedactorGroupTests() {
    }

    public static void run(Checks checks) {
        String longKey = "sk-testkey1234567890";

        checks.isTrue(Redactor.hasSensitive("看看这个 " + longKey, null), "已知形态的 Key 应被识别");
        checks.notContains(Redactor.scrub("看看这个 " + longKey, null), longKey, "Key 应被遮盖");
        checks.contains(Redactor.scrub("看看这个 " + longKey, null), "[已隐藏]", "遮盖应留下标记");

        checks.isTrue(Redactor.hasSensitive("我的密钥是 " + longKey, longKey), "已知 Key 原文应被识别");
        checks.notContains(Redactor.scrub("我的密钥是 " + longKey, longKey), longKey, "已知 Key 应被遮盖");

        checks.isTrue(Redactor.hasSensitive("秘密 abc", "abc"), "短已知 Key 应能被识别");
        checks.equal("秘密 abc", Redactor.scrub("秘密 abc", "abc"), "短 Key 不做文本替换，由调用方拦截");

        checks.isTrue(Redactor.hasSensitive("https://user:pass@example.com/x", null), "带账号的链接应被识别");
        checks.notContains(Redactor.scrub("https://user:pass@example.com/x", null), "pass",
                "链接里的账号信息应被遮盖");

        checks.isTrue(Redactor.hasSensitive("Authorization: Bearer abcdefghijklmn", null), "Bearer 令牌应被识别");
        checks.notContains(Redactor.scrub("Authorization: Bearer abcdefghijklmn", null), "abcdefghijklmn",
                "Bearer 令牌应被遮盖");

        checks.isTrue(Redactor.hasSensitive("token: secretvalue1234", null), "敏感字段赋值应被识别");
        checks.notContains(Redactor.scrub("token: secretvalue1234", null), "secretvalue1234",
                "敏感字段值应被遮盖");

        checks.isTrue(Redactor.hasSensitive("https://api.example.com/x?token=abcdef", null), "URL 查询串里的令牌应被识别");
        checks.notContains(Redactor.scrub("https://api.example.com/x?token=abcdef", null), "abcdef",
                "URL 查询串里的令牌应被遮盖");

        checks.isTrue(!Redactor.hasSensitive("今天天气怎么样", null), "普通问题不应被误判");
        checks.equal("今天天气怎么样", Redactor.scrub("今天天气怎么样", null), "普通文本不应被改动");
        checks.equal("The token is fine", Redactor.scrub("The token is fine", null),
                "不含赋值的普通英文不应被改动");
    }
}
