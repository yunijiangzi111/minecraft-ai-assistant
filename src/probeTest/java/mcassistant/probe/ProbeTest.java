package mcassistant.probe;

import mcassistant.core.CredentialGroupTests;

/**
 * 离线测试总入口（不接触真实 API）：配置、敏感内容、聊天文本、问答流程、HTTP 映射、本机凭据、
 * 本地数据与预设、一次搜索、合包解析层。
 * 由 Gradle 的 probeTest 任务执行，也可直接用 java 运行。
 */
public final class ProbeTest {
    private ProbeTest() {
    }

    public static void main(String[] args) throws Exception {
        long started = System.nanoTime();
        Checks checks = new Checks();

        SettingsGroupTests.run(checks);
        mcassistant.core.ProviderTests.run(checks);
        mcassistant.core.RouteTests.run(checks);
        TerminalTests.run(checks);
        TerminalRegressionTests.run(checks);
        RedactorGroupTests.run(checks);
        ChatTextGroupTests.run(checks);
        QueryFlowGroupTests.run(checks);
        HttpGroupTests.run(checks);
        ResponseLimitTests.run(checks);
        RequestLifecycleTests.run(checks);
        LevelProposalGroupTests.run(checks);
        CredentialGroupTests.run(checks);
        LocalGroupTests.run(checks);
        StockTests.run(checks);
        ProcessTests.run(checks);
        SupplyTests.run(checks);
        CapacityTests.run(checks);
        ComparisonTests.run(checks);
        SearchGroupTests.run(checks);
        BridgeGroupTests.run(checks);
        LanguageTests.run(checks);

        long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
        System.out.println("probeTest: " + checks.total() + " 项断言，" + checks.failures()
                + " 项失败，" + elapsedMs + " ms");
        if (checks.failures() > 0) {
            System.out.println("PROBE-TEST FAILED");
            System.exit(1);
        }
        System.out.println("PROBE-TEST OK");
    }
}
