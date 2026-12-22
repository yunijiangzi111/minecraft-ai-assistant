package mcassistant.probe;

import mcassistant.core.*;
import mcassistant.core.search.*;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Move the background and game-thread queues independently to reproduce late callbacks. */
final class RequestLifecycleTests {
    private final ArrayDeque<Runnable> worker = new ArrayDeque<>();
    private final ArrayDeque<Runnable> game = new ArrayDeque<>();
    private final List<String> shared = new ArrayList<>();
    private final List<String> local = new ArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final Diagnostics log;
    private AssistantSettings settings = ModelProvider.QWEN.defaults();
    private final Checks c;

    private RequestLifecycleTests(Checks c, Diagnostics log) {
        this.c = c;
        this.log = log;
    }

    static void run(Checks c) throws Exception {
        var log = new Diagnostics(Files.createTempDirectory("mcai-lifecycle").resolve("diagnostics.log"));
        new RequestLifecycleTests(c, log).privateLookup();
        new RequestLifecycleTests(c, log).chat();
        new RequestLifecycleTests(c, log).plan();
        new RequestLifecycleTests(c, log).search();
        new RequestLifecycleTests(c, log).interrupt();
        String records = Files.readString(log.file());
        for (String raw : List.of("fixture-", "late-reply", "sample-query", "example.org", "https://")) {
            c.notContains(records, raw, "No raw data in diagnostics");
        }
    }

    private QueryEngine engine(Executor executor, ChatClient client) {
        var q = new QueryEngine(local::add, shared::add, () -> settings, () -> "fixture-model",
                () -> "fixture-search", client, log, executor, game::add);
        q.setPublicAnswers(true);
        return q;
    }

    private void privateLookup() {
        var q = engine(worker::add, (url, model, key, text) -> ApiResult.success("unexpected"));
        q.setLocalProvider(input -> input.equals("held")
                ? mcassistant.core.local.LocalAnswer.of(List.of("private-item fixture-model")) : null);
        q.setActionResolver(input -> { throw new AssertionError("No actions in read-only mode"); });
        q.submitLocal("held");
        c.contains(local.toString(), "private-item", "Private lookup displays item locally");
        c.notContains(local.toString(), "fixture-model", "Private lookup still masks credentials");
        for (String text : List.of("unsupported", "set time to day", "run /say recipe", "给我加1级经验等级")) {
            local.clear();
            q.submitLocal(text);
            c.contains(local.toString(), "未联网", "Unrecognized local query must stop here");
        }
        c.isTrue(worker.isEmpty() && shared.isEmpty(), "Local-only lookup never uses worker or public chat");
        c.isTrue(q.publicAnswers(), "One-shot lookup preserves sharing setting");
        q.submit("held");
        c.contains(shared.toString(), "private-item", "Normal lookup still honors public mode");
    }

    private void chat() {
        var q = engine(worker::add, (url, model, key, text) -> {
            calls.incrementAndGet();
            return ApiResult.success("late-reply " + text);
        });
        q.submit("sample-query queued");
        q.cancel();
        worker.remove().run();
        c.equal(0, calls.get(), "Cancelled queued chat never reaches provider");
        c.contains(q.status(), "次数：0", "Queued cancellation is not a request");
        while (!game.isEmpty()) game.remove().run();
        q.submit("sample-query first");
        worker.remove().run();
        q.cancel();
        c.isTrue(q.publicAnswers(), "Cancel preserves the explicit sharing preference");
        c.notContains(q.status(), "进行中", "Cancel releases busy state immediately");
        game.remove().run();
        c.notContains(shared.toString() + local, "late-reply", "Cancelled answer discarded entirely");
        q.submit("sample-query second");
        worker.remove().run();
        q.invalidateModel();
        settings = ModelProvider.DEEPSEEK.defaults();
        q.submit("sample-query third");
        game.remove().run();
        c.contains(q.status(), "进行中", "Old callback cannot release new request");
        worker.remove().run();
        game.remove().run();
        c.notContains(shared.toString() + local, "late-reply sample-query second", "Old provider suppressed");
        c.contains(local.toString(), "late-reply sample-query third", "New provider replies privately");
    }

    private void plan() {
        for (ApiResult result : List.of(ApiResult.failure(ApiOutcome.INVALID_RESPONSE),
                ApiResult.failure(ApiOutcome.TOOL_UNAVAILABLE), ApiResult.directive("time"))) {
            calls.set(0);
            var q = engine(worker::add, (url, model, key, text) -> {
                calls.incrementAndGet();
                return result;
            });
            q.setProposalChecks(() -> "world", command -> true);
            q.setCommandCatalog(() -> List.of("time"), root -> "time set day");
            q.submit("sample-query");
            worker.remove().run();
            game.remove().run();
            boolean needsDraft = result.directive() != null;
            c.equal(needsDraft ? 1 : 0, worker.size(), "Only a valid tool request queues a second stage");
            if (!needsDraft) c.contains(local.toString(), result.outcome().code(), "A failed call ends with a local diagnostic");
            q.cancel();
            if (needsDraft) worker.remove().run();
            c.equal(1, calls.get(), "No automatic recovery calls, no cancelled draft");
            c.contains(q.status(), "次数：1", "Count only started planning calls");
            while (!game.isEmpty()) game.remove().run();
            c.isTrue(shared.isEmpty(), "Cancelled planning stays private");
        }
    }

    private void search() {
        var flow = new SearchFlow(local::add, shared::add, () -> settings, () -> "fixture-model",
                () -> "fixture-search", (key, query) -> {
                    calls.incrementAndGet();
                    return SearchResult.success(List.of(new SearchHit("title", "https://example.org", "snippet")));
                }, (url, model, key, text) -> {
                    calls.incrementAndGet();
                    return ApiResult.success("late-reply");
                }, log, worker::add, game::add);
        for (int steps = 0; steps < 4; steps++) {
            flow.reset();
            calls.set(0);
            flow.setEnabled(true);
            flow.submit("sample-query", true);
            shared.clear();
            if (steps >= 1) worker.remove().run();
            if (steps >= 2) game.remove().run();
            if (steps >= 3) worker.remove().run();
            flow.setEnabled(true);
            flow.invalidateModel();
            while (!worker.isEmpty()) worker.remove().run();
            while (!game.isEmpty()) game.remove().run();
            int searches = steps >= 1 ? 1 : 0;
            int summaries = steps >= 3 ? 1 : 0;
            c.equal(searches + summaries, calls.get(), "No further calls after search cancellation");
            c.contains(flow.status(), "搜索请求 " + searches + " 次，模型总结 " + summaries, "Started calls only");
            c.isTrue(!flow.enabled() && !flow.status().contains("进行中"), "Search disarmed and idle");
            c.isTrue(shared.isEmpty() && local.isEmpty(), "No late results, summaries or source links");
        }
    }

    private void interrupt() throws Exception {
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var q = engine(pool, (url, model, key, text) -> {
                started.countDown();
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException expected) {
                    interrupted.countDown();
                    Thread.currentThread().interrupt();
                }
                return ApiResult.success("late-reply");
            });
            q.submit("sample-query");
            c.isTrue(started.await(2, TimeUnit.SECONDS), "Worker began request");
            q.cancel();
            c.isTrue(interrupted.await(1, TimeUnit.SECONDS), "Cancellation interrupts running network worker");
        }
        game.forEach(Runnable::run);
        c.notContains(shared.toString() + local, "late-reply", "Ignore even a successful response after interruption");
    }
}
