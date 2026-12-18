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

package de.splatgames.aether.nodes.tree;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves that record-tree helpers use heap-backed iteration rather than the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesDeepTest {

    /**
     * Depth far above the recursive record-method overflow boundary on a 256 KiB stack.
     */
    private static final int DEEP_EDGES = 100_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand record levels complete on a 256 KiB stack")
    void handlesOneHundredThousandLevelsIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(
                null, RecordTreesDeepTest::verifyDeepOperations, "deep-records", 256L * 1024L);
        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        final boolean completed = thread.join(Duration.ofSeconds(60));

        assertThat(completed).as("deep record operations completed within ten seconds").isTrue();
        assertThat(failure.get()).isNull();
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("a two-thousand-level dump completes and contains the expected final indentation")
    void dumpsTwoThousandLevelsIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            final String dump = RecordFixtures.TREES.dump(RecordFixtures.chain(2_000));
            assertThat(dump).endsWith("  ".repeat(2_000) + "operand: Num(value=0)\n");
        }, "deep-record-dump", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        final boolean completed = thread.join(Duration.ofSeconds(60));

        assertThat(completed).as("deep record dump completed within ten seconds").isTrue();
        assertThat(failure.get()).isNull();
    }

    /**
     * Runs every depth-sensitive helper over shared fixtures far deeper than the recursive boundary.
     */
    private static void verifyDeepOperations() {
        final RecordFixtures.Expr first = RecordFixtures.chain(DEEP_EDGES);
        final RecordFixtures.Expr second = RecordFixtures.chain(DEEP_EDGES);

        assertThat(RecordFixtures.TREES.equal(first, second)).isTrue();
        assertThat(RecordFixtures.TREES.hash(first)).isEqualTo(RecordFixtures.TREES.hash(second));
        assertThat(RecordFixtures.TREES.unshare(first)).isSameAs(first);
        assertThat(RecordFixtures.TREES.copy(first)).isNotSameAs(first);
        assertThat(RecordFixtures.TREES.rewriter().bottomUp(first, Strategy.identity())).isSameAs(first);
        assertThat(RecordFixtures.TREES.rewriter().once(
                first,
                Strategy.rule(RecordFixtures.Num.class, number -> new RecordFixtures.Num(number.value() + 1))))
                .isNotNull();

        assertThatThrownBy(() -> first.equals(second)).isInstanceOf(StackOverflowError.class);
        assertThatThrownBy(first::hashCode).isInstanceOf(StackOverflowError.class);
        assertThatThrownBy(first::toString).isInstanceOf(StackOverflowError.class);
    }
}
