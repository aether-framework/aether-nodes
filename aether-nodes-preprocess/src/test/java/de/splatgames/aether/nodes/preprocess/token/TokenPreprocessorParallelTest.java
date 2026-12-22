/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies concurrent reuse of one token engine and one immutable macro table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorParallelTest {

    /**
     * Maximum wait for one parallel preprocessing lifecycle event.
     */
    private static final long ASYNC_WAIT_SECONDS = 60L;

    /**
     * Maximum cleanup wait after interrupting a worker that did not finish.
     */
    private static final long CLEANUP_WAIT_SECONDS = 60L;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("two platform threads reuse one engine and table over independent source maps")
    void runsSharedEngineAndTableInParallel() throws InterruptedException {
        final ProceduralMacro procedural = ProceduralMacro.objectLike("P", (invocation, out) -> {
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), "7");
            return MacroResult.expanded();
        });
        final ArrayList<MacroDefinition> definitions = new ArrayList<>(MiniCpp.table(
                "A 1", "F(x) x + A").macros());
        definitions.add(procedural);
        final MacroTable table = MacroTable.of(definitions);
        final TokenPreprocessor engine = MiniCpp.engine();
        final String input = "F(a) P A\n".repeat(2_000);
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<List<String>> first = new AtomicReference<>();
        final AtomicReference<List<String>> second = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread firstThread = worker("token-parallel-1", engine, table, input, ready, start, first, failure);
        final Thread secondThread = worker("token-parallel-2", engine, table, input, ready, start, second, failure);

        firstThread.start();
        secondThread.start();
        final boolean bothReady = ready.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);
        start.countDown();
        firstThread.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));
        secondThread.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));
        if (firstThread.isAlive()) {
            firstThread.interrupt();
            firstThread.join(TimeUnit.SECONDS.toMillis(CLEANUP_WAIT_SECONDS));
        }
        if (secondThread.isAlive()) {
            secondThread.interrupt();
            secondThread.join(TimeUnit.SECONDS.toMillis(CLEANUP_WAIT_SECONDS));
        }

        assertAll(
                () -> assertThat(bothReady).isTrue(),
                () -> assertThat(firstThread.isAlive()).isFalse(),
                () -> assertThat(secondThread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(first.get()).isEqualTo(second.get()),
                () -> assertThat(first.get()).hasSize(10_000));
    }

    /**
     * Creates one bounded daemon platform worker.
     *
     * @param name thread name
     * @param engine shared immutable engine
     * @param table shared immutable table
     * @param input root source text
     * @param ready readiness latch
     * @param start common start latch
     * @param result destination spellings
     * @param failure first failure destination
     * @return unstarted worker
     */
    @NotNull
    private static Thread worker(@NotNull final String name,
            @NotNull final TokenPreprocessor engine,
            @NotNull final MacroTable table,
            @NotNull final String input,
            @NotNull final CountDownLatch ready,
            @NotNull final CountDownLatch start,
            @NotNull final AtomicReference<List<String>> result,
            @NotNull final AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().name(name).daemon(true).unstarted(() -> {
            ready.countDown();
            try {
                if (!start.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("parallel start latch timed out");
                }
                final SourceMap sources = SourceMap.create();
                final SourceUnit root = sources.addRoot(SourceText.of(name + ".c", input));
                final Diagnostics diagnostics = Diagnostics.create();
                final ExpandedTokens output = engine.run(PreprocessRequest.of(root, diagnostics), table);
                if (!MiniCpp.codes(diagnostics).isEmpty()) {
                    throw new IllegalStateException("unexpected diagnostics: " + MiniCpp.codes(diagnostics));
                }
                final ArrayList<String> texts = new ArrayList<>(output.size() - 1);
                for (int index = 0; index < output.size() - 1; index++) {
                    texts.add(output.text(index));
                }
                result.set(List.copyOf(texts));
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        });
    }
}
