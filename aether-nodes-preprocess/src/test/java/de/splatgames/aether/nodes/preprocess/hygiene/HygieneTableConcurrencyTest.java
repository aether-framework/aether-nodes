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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies concurrent first derivation against a sequential table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTableConcurrencyTest {

    @Test
    @DisplayName("concurrent shuffled first queries produce the same relation and table size as sequential queries")
    void concurrentQueriesMatchSequentialTable() throws InterruptedException {
        final TokenBuffer body = MiniCpp.tokens("{ int tmp = a; a = b; b = tmp; }");
        final FunctionMacro swap = new FunctionMacro(
                "swap",
                List.of("a", "b"),
                false,
                TokenSlice.of(body, 0, body.size() - 1),
                null,
                HygieneMode.MIXED_SITE);
        final MacroTable macros = MacroTable.of(List.of(swap));
        final MiniCpp.Run run = MiniCpp.run("swap(tmp, x); ".repeat(64), macros);
        final ExpandedTokens tokens = run.output();
        final HygieneTable sequential = HygieneTable.create(tokens.sources());
        final ArrayList<List<HygieneTable.Mark>> expected = new ArrayList<>(tokens.size());
        for (int index = 0; index < tokens.size(); index++) {
            expected.add(sequential.marks(sequential.contextOf(tokens, index)));
        }

        final HygieneTable concurrent = HygieneTable.create(tokens.sources());
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final ArrayList<Thread> threads = new ArrayList<>();
        for (int worker = 0; worker < 8; worker++) {
            final ArrayList<Integer> order = new ArrayList<>();
            for (int index = 0; index < tokens.size(); index++) {
                order.add(index);
            }
            Collections.shuffle(order, new Random(0x4879_6769L + worker));
            final Thread thread = new Thread(() -> {
                try {
                    assertThat(start.await(60, TimeUnit.SECONDS)).as("start latch opened").isTrue();
                    for (final int index : order) {
                        assertThat(concurrent.marks(concurrent.contextOf(tokens, index)))
                                .isEqualTo(expected.get(index));
                    }
                } catch (final Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                }
            }, "hygiene-query-" + worker);
            thread.setDaemon(true);
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (final Thread thread : threads) {
            thread.join(10_000L);
            assertThat(thread.isAlive()).as("worker %s completed", thread.getName()).isFalse();
        }
        if (failure.get() != null) {
            throw new AssertionError("concurrent hygiene query failed", failure.get());
        }
        assertThat(concurrent.size()).isEqualTo(sequential.size());
    }
}
