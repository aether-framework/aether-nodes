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

package de.splatgames.aether.nodes.syntax.green;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that green construction and whole-tree operations avoid the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenDeepTreeTest {

    /**
     * Exercises depth far beyond the stack capacity selected for the worker thread.
     */
    private static final int DEPTH = 100_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand levels survive on a 256 KiB thread stack")
    void handlesVeryDeepTreesIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final GreenNode first = buildDeepTree();
                final GreenNode second = buildDeepTree();
                final StringBuilder out = new StringBuilder();
                first.writeText(out);

                assertAll(
                        () -> assertThat(first.textLength()).isEqualTo(1),
                        () -> assertThat(first.text()).isEqualTo("x"),
                        () -> assertThat(out).hasToString("x"),
                        () -> assertThat(first.isEquivalentTo(second)).isTrue(),
                        () -> assertThat(first.containsError()).isFalse(),
                        () -> assertThat(first.toString()).doesNotContain("\n", "\r"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "green-deep", 256L * 1024L);

        thread.start();
        thread.join();

        final Throwable throwable = failure.get();
        if (throwable != null) {
            throw new AssertionError("deep green operation failed", throwable);
        }
    }

    /**
     * Builds a left-deep unary chain with one token leaf.
     *
     * @return the immutable root
     */
    @NotNull
    private static GreenNode buildDeepTree() {
        final GreenBuilder builder = GreenBuilder.create();
        for (int level = 0; level < DEPTH; level++) {
            builder.startNode(LIST);
        }
        builder.token(NUMBER, "x");
        for (int level = 0; level < DEPTH; level++) {
            builder.finishNode();
        }
        return builder.finish();
    }
}
