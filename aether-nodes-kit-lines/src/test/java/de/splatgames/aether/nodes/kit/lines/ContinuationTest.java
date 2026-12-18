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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies continuation factories, sentinels and default callback behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContinuationTest {

    @Test
    @DisplayName("built-in factories return one shared immutable strategy each")
    void sharesBuiltInStrategies() {
        assertAll(
                () -> assertThat(Continuation.none()).isSameAs(Continuation.none()),
                () -> assertThat(Continuation.backslash()).isSameAs(Continuation.backslash()),
                () -> assertThat(Continuation.indentation()).isSameAs(Continuation.indentation()));
    }

    @Test
    @DisplayName("none rejects continuation and exposes stable direct callback answers")
    void exposesNoContinuationBehaviour() {
        final Continuation none = Continuation.none();
        final ReaderLine line = line("abc");
        final FakeState state = FakeState.of(0, false);

        assertAll(
                () -> assertThat(Continuation.NO_MARKER).isEqualTo(-1),
                () -> assertThat(none.canStart(line)).isFalse(),
                () -> assertThat(none.markerStart(line)).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(none.markerProblem(line)).isNull(),
                () -> assertThat(none.follow(state, line)).isSameAs(Continuation.Verdict.END),
                () -> assertThat(none.joiner()).isEmpty(),
                () -> assertThat(none.toString()).isEqualTo("Continuation.none()"));
    }

    @Test
    @DisplayName("default piece bounds retain indentation and end before a marker")
    void usesDefaultPieceBounds() {
        final ReaderLine line = line("abc");
        final FakeState state = FakeState.of(0, true);
        final Continuation unmarked = new FixedMarkerContinuation(Continuation.NO_MARKER);
        final Continuation marked = new FixedMarkerContinuation(2);

        assertAll(
                () -> assertThat(unmarked.canStart(line)).isTrue(),
                () -> assertThat(unmarked.markerProblem(line)).isNull(),
                () -> assertThat(unmarked.pieceStart(state, line)).isZero(),
                () -> assertThat(unmarked.pieceEnd(state, line)).isEqualTo(3),
                () -> assertThat(marked.pieceStart(state, line)).isZero(),
                () -> assertThat(marked.pieceEnd(state, line)).isEqualTo(2));
    }

    @Test
    @DisplayName("default callbacks reject null flyweights and state")
    void rejectsNullForDefaultCallbacks() {
        final Continuation strategy = new FixedMarkerContinuation(Continuation.NO_MARKER);
        final ReaderLine line = line("a");
        final FakeState state = FakeState.of(0, false);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> strategy.canStart(null)).withMessage("head"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.markerProblem(null)).withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceStart(null, line)).withMessage("state"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceStart(state, null)).withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceEnd(null, line)).withMessage("state"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceEnd(state, null)).withMessage("next"));
    }

    /**
     * Creates and positions one single-line test flyweight.
     */
    @NotNull
    private static ReaderLine line(@NotNull final String text) {
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 1);
        line.moveTo(0);
        return line;
    }

    /**
     * Supplies one fixed marker while inheriting the interface's default callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixedMarkerContinuation implements Continuation {

        /**
         * Marker returned for every physical line.
         */
        private final int marker;

        /**
         * Creates a strategy with one fixed marker answer.
         *
         * @param marker the marker answer
         */
        private FixedMarkerContinuation(final int marker) {
            this.marker = marker;
        }

        /**
         * Returns the configured marker.
         *
         * @param line the physical line
         * @return the fixed answer
         * @throws NullPointerException if {@code line} is {@code null}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return this.marker;
        }

        /**
         * Ends before the next line.
         *
         * @param state the current state
         * @param next the following physical line
         * @return {@link Verdict#END}
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return Verdict.END;
        }

        /**
         * Returns an empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }
    }
}
