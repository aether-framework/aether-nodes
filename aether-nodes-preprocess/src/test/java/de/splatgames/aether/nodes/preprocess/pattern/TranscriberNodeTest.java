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

package de.splatgames.aether.nodes.preprocess.pattern;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies transcriber-node validation, copying, rendering, and stack-safe value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TranscriberNodeTest {

    @Test
    @DisplayName("leaf output nodes validate ranges and names")
    void validatesLeafNodes() {
        assertAll(
                () -> assertThat(new TranscriberNode.Copy(2, 2).toString()).isEqualTo("Copy[from=2, to=2]"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new TranscriberNode.Copy(-1, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new TranscriberNode.Copy(2, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new TranscriberNode.Var("", null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new TranscriberNode.Var(null, null)));
    }

    @Test
    @DisplayName("recursive output nodes copy bodies and render shallow descriptions")
    void validatesRecursiveNodes() {
        final List<TranscriberNode> mutable = new ArrayList<>();
        mutable.add(new TranscriberNode.Var("x", null));
        final TranscriberNode.RepeatOut repeat = new TranscriberNode.RepeatOut(
                mutable, new TranscriberNode.Copy(1, 2), null);
        final TranscriberNode.DelimitedOut delimited = new TranscriberNode.DelimitedOut(0, 2, mutable);
        mutable.clear();

        assertAll(
                () -> assertThat(repeat.body()).hasSize(1),
                () -> assertThat(repeat.toString()).isEqualTo("RepeatOut[1 nodes, separator]"),
                () -> assertThat(delimited.body()).hasSize(1),
                () -> assertThat(delimited.toString()).isEqualTo("DelimitedOut[open=0, close=2, 1 nodes]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TranscriberNode.RepeatOut(List.of(), null, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new TranscriberNode.RepeatOut(null, null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TranscriberNode.DelimitedOut(-1, 2, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TranscriberNode.DelimitedOut(2, 2, List.of())));
    }

    @Test
    @DisplayName("one hundred thousand nested output repetitions compare and hash on a small stack")
    void handlesDeepStructureOnSmallStack() throws InterruptedException {
        final TranscriberNode left = chain(100_000, "x");
        final TranscriberNode right = chain(100_000, "x");
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(left).isEqualTo(right);
                assertThat(left.hashCode()).isEqualTo(right.hashCode());
                assertThat(left.toString()).isEqualTo("RepeatOut[1 nodes]");
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "transcriber-node-small-stack", 256 * 1_024L);

        thread.start();
        thread.join(10_000);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep transcriber worker terminated").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    /**
     * Builds a repetition chain around one variable.
     *
     * @param depth repetition depth
     * @param name innermost variable name
     * @return outer transcriber node
     */
    @NotNull
    private static TranscriberNode chain(final int depth, @NotNull final String name) {
        TranscriberNode node = new TranscriberNode.Var(name, null);
        for (int index = 0; index < depth; index++) {
            node = new TranscriberNode.RepeatOut(List.of(node), null, null);
        }
        return node;
    }
}
