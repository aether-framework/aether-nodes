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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;
import java.util.AbstractCollection;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cancellation polling, canonical identities and flat combinations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancellationTest {

    @Test
    @DisplayName("NONE is the canonical deterministic token that never cancels")
    void noneNeverCancels() {
        assertAll(
                () -> assertThat(Cancellation.NONE.isCancelled()).isFalse(),
                () -> Cancellation.NONE.checkCancelled(),
                () -> assertThat(Cancellation.none()).isSameAs(Cancellation.NONE),
                () -> assertThat(Cancellation.NONE).hasToString("Cancellation.NONE"));
    }

    @Test
    @DisplayName("the default check throws the shared cancellation exception")
    void defaultCheckUsesSharedException() {
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(cancelled::checkCancelled).isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("binary combinations preserve identity for NONE and duplicates")
    void normalizesBinaryIdentities() {
        final NamedCancellation token = new NamedCancellation("A");

        assertAll(
                () -> assertThat(Cancellation.anyOf(Cancellation.NONE, token)).isSameAs(token),
                () -> assertThat(Cancellation.anyOf(token, Cancellation.NONE)).isSameAs(token),
                () -> assertThat(Cancellation.anyOf(Cancellation.NONE, Cancellation.NONE))
                        .isSameAs(Cancellation.NONE),
                () -> assertThat(Cancellation.anyOf(token, token)).isSameAs(token));
    }

    @Test
    @DisplayName("a combination polls components in order and sees either mutable flag")
    void pollsComponentsInOrder() {
        final NamedCancellation first = new NamedCancellation("A");
        final NamedCancellation second = new NamedCancellation("B");
        final Cancellation combination = Cancellation.anyOf(first, second);

        assertThat(combination.isCancelled()).isFalse();
        second.cancel();
        assertThat(combination.isCancelled()).isTrue();
        second.reset();
        first.cancel();
        assertThat(combination.isCancelled()).isTrue();
    }

    @Test
    @DisplayName("the first cancelled component preserves its exception instance")
    void preservesFirstCancellationReason() {
        final TestCancelled firstReason = new TestCancelled("first");
        final TestCancelled secondReason = new TestCancelled("second");
        final Cancellation first = new ReasonCancellation("A", firstReason);
        final Cancellation second = new ReasonCancellation("B", secondReason);
        final Cancellation combination = Cancellation.anyOf(first, second);

        assertThatThrownBy(combination::checkCancelled).isSameAs(firstReason);
    }

    @Test
    @DisplayName("nested combinations flatten into one deterministic polling order")
    void flattensNestedCombinations() {
        final NamedCancellation first = new NamedCancellation("A");
        final NamedCancellation second = new NamedCancellation("B");
        final NamedCancellation third = new NamedCancellation("C");

        final Cancellation combination = Cancellation.anyOf(Cancellation.anyOf(first, second), third);

        assertThat(combination).hasToString("Cancellation.anyOf[A, B, C]");
    }

    @Test
    @DisplayName("collection combinations normalize an array snapshot")
    void normalizesCollectionSnapshot() {
        final NamedCancellation first = new NamedCancellation("A");
        final NamedCancellation second = new NamedCancellation("B");

        assertAll(
                () -> assertThat(Cancellation.anyOf(List.of())).isSameAs(Cancellation.NONE),
                () -> assertThat(Cancellation.anyOf(List.of(Cancellation.NONE))).isSameAs(Cancellation.NONE),
                () -> assertThat(Cancellation.anyOf(List.of(first))).isSameAs(first),
                () -> assertThat(Cancellation.anyOf(Arrays.asList(first, Cancellation.NONE, first, second)))
                        .hasToString("Cancellation.anyOf[A, B]"));
    }

    @Test
    @DisplayName("combination factories reject nulls with parameter and snapshot index messages")
    void rejectsNulls() {
        final NamedCancellation token = new NamedCancellation("A");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Cancellation.anyOf(null, token))
                        .withMessage("first"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Cancellation.anyOf(token, null))
                        .withMessage("second"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Cancellation.anyOf((List<Cancellation>) null))
                        .withMessage("cancellations"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Cancellation.anyOf(Arrays.asList(token, null)))
                        .withMessage("cancellations contains null at index 1"));
    }

    @Test
    @DisplayName("collection combinations validate the array snapshot rather than the iterator")
    void validatesCollectionArraySnapshot() {
        final NamedCancellation token = new NamedCancellation("A");
        final Collection<Cancellation> cancellations = new SnapshotMismatchCollection(token);

        assertThatNullPointerException()
                .isThrownBy(() -> Cancellation.anyOf(cancellations))
                .withMessage("cancellations contains null at index 1");
    }

    /**
     * Presents a null array element that direct collection iteration would not reveal.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SnapshotMismatchCollection extends AbstractCollection<Cancellation> {

        /**
         * Non-null component returned by ordinary collection iteration.
         */
        @NotNull
        private final Cancellation component;

        /**
         * Creates a collection with different array and iterator contents.
         *
         * @param component the non-null value yielded by the iterator
         */
        private SnapshotMismatchCollection(@NotNull final Cancellation component) {
            this.component = component;
        }

        /**
         * Returns an iterator that deliberately hides the null returned by {@link #toArray()}.
         *
         * @return an iterator over the non-null component only
         */
        @NotNull
        @Override
        public Iterator<Cancellation> iterator() {
            return List.of(this.component).iterator();
        }

        /**
         * Returns the iterator-visible element count.
         *
         * @return one
         */
        @Override
        public int size() {
            return 1;
        }

        /**
         * Returns the array snapshot prescribed by this test collection.
         *
         * @return a snapshot with a null element at index one
         */
        @NotNull
        @Override
        public Object[] toArray() {
            return new Object[]{this.component, null};
        }
    }

    /**
     * Supplies a named, resettable cancellation flag for combination tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NamedCancellation implements Cancellation {

        /**
         * Stable text shown by combination rendering.
         */
        @NotNull
        private final String name;

        /**
         * Thread-safe polling state.
         */
        @NotNull
        private final AtomicBoolean cancelled = new AtomicBoolean();

        /**
         * Creates an initially live named token.
         *
         * @param name the rendered name
         */
        private NamedCancellation(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Reports the current flag.
         *
         * @return the current cancellation state
         */
        @Override
        public boolean isCancelled() {
            return this.cancelled.get();
        }

        /**
         * Sets the test flag.
         */
        private void cancel() {
            this.cancelled.set(true);
        }

        /**
         * Clears the test flag to verify non-sticky polling.
         */
        private void reset() {
            this.cancelled.set(false);
        }

        /**
         * Returns the deterministic test name.
         *
         * @return the configured name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * Always reports cancellation and throws one preallocated reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancellation implements Cancellation {

        /**
         * Stable text shown by combination rendering.
         */
        @NotNull
        private final String name;

        /**
         * Exact exception expected by the caller.
         */
        @NotNull
        private final TestCancelled reason;

        /**
         * Creates a named reason token.
         *
         * @param name the rendered name
         * @param reason the exception to propagate
         */
        private ReasonCancellation(@NotNull final String name, @NotNull final TestCancelled reason) {
            this.name = name;
            this.reason = reason;
        }

        /**
         * Reports permanent cancellation.
         *
         * @return always {@code true}
         */
        @Override
        public boolean isCancelled() {
            return true;
        }

        /**
         * Throws the configured reason instance.
         *
         * @throws TestCancelled always
         */
        @Override
        public void checkCancelled() {
            throw this.reason;
        }

        /**
         * Returns the deterministic test name.
         *
         * @return the configured name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * Exposes the protected cancellation constructor for identity tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestCancelled extends CancelledException {

        /**
         * Serialization version for the test subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless test reason.
         *
         * @param message the reason text
         */
        private TestCancelled(@NotNull final String message) {
            super(message, false);
        }
    }
}
