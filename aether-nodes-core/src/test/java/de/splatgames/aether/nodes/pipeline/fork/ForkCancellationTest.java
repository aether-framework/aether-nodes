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

package de.splatgames.aether.nodes.pipeline.fork;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies index-directed sibling cancellation and iterative parent-chain polling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkCancellationTest {

    @Test
    @DisplayName("a failed index cancels only higher-index siblings")
    void cancellationUsesIndexDirection() {
        final AtomicInteger failedIndex = new AtomicInteger(1);
        final ForkCancellation zero = new ForkCancellation(Cancellation.NONE, failedIndex, 0);
        final ForkCancellation one = new ForkCancellation(Cancellation.NONE, failedIndex, 1);
        final ForkCancellation two = new ForkCancellation(Cancellation.NONE, failedIndex, 2);

        assertAll(
                () -> assertThat(zero.isCancelled()).isFalse(),
                () -> assertThat(one.isCancelled()).isFalse(),
                () -> assertThat(two.isCancelled()).isTrue(),
                () -> assertThatThrownBy(two::checkCancelled).isSameAs(CancelledException.shared()),
                () -> assertThat(two.toString())
                        .isEqualTo("ForkCancellation[index=2, siblingFailed=true]"));
    }

    @Test
    @DisplayName("construction rejects a null parent, task group or failure counter")
    void rejectsNullConstructionArguments() {
        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);

        assertAll(
                () -> assertThatThrownBy(() -> new ForkCancellation(null, failedIndex, 0))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("parent"),
                () -> assertThatThrownBy(() -> new ForkCancellation(Cancellation.NONE, null, 0))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("failedIndex"),
                () -> assertThatThrownBy(() -> new ForkCancellation(Cancellation.NONE, null, failedIndex, 0))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("taskGroup"));
    }

    @Test
    @DisplayName("parent cancellation is reported before sibling cancellation at every nested level")
    void preservesParentReason() {
        final ReasonCancelled reason = new ReasonCancelled();
        final Cancellation parent = new ReasonCancellation(reason);
        final ForkCancellation outer = new ForkCancellation(parent, new AtomicInteger(0), 1);
        final ForkCancellation inner = new ForkCancellation(outer, new AtomicInteger(0), 1);

        assertAll(
                () -> assertThat(inner.isCancelled()).isTrue(),
                () -> assertThatThrownBy(inner::checkCancelled).isSameAs(reason));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand nested fork tokens poll without using the Java stack")
    void deepChainIsIterative() {
        final AtomicInteger noFailure = new AtomicInteger(Integer.MAX_VALUE);
        Cancellation token = Cancellation.NONE;
        for (int depth = 0; depth < 100_000; depth++) {
            token = new ForkCancellation(token, noFailure, 0);
        }
        final Cancellation deepest = token;

        assertAll(
                () -> assertThat(deepest.isCancelled()).isFalse(),
                deepest::checkCancelled);
    }

    /**
     * Supplies an always-cancelled parent token with one fixed reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancellation implements Cancellation {

        /**
         * Fixed cancellation reason.
         */
        @NotNull
        private final ReasonCancelled reason;

        /**
         * Creates one cancelled token.
         *
         * @param reason the fixed reason
         */
        private ReasonCancellation(@NotNull final ReasonCancelled reason) {
            this.reason = reason;
        }

        /**
         * Reports the fixed cancelled state.
         *
         * @return {@code true}
         */
        @Override
        public boolean isCancelled() {
            return true;
        }

        /**
         * Throws the fixed reason.
         *
         * @throws ReasonCancelled always
         */
        @Override
        public void checkCancelled() {
            throw this.reason;
        }
    }

    /**
     * Supplies an identity-distinct parent cancellation reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancelled extends CancelledException {

        /**
         * Serialization identity for the test reason.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates one stackless test reason.
         */
        private ReasonCancelled() {
            super("parent cancelled", false);
        }
    }
}
