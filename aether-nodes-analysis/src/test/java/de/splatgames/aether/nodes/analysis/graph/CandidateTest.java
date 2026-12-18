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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies candidate copying, value semantics and bounded debug rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CandidateTest {

    @Test
    @DisplayName("candidate paths are copied and remain unmodifiable")
    void copiesPath() {
        final List<ResolutionStep<GraphFixtures.Label>> source = new ArrayList<>();
        source.add(new ResolutionStep<>(new ScopeId(0), GraphFixtures.Label.PARENT, new ScopeId(1)));
        final Candidate<GraphFixtures.Decl, GraphFixtures.Label> candidate =
                new Candidate<>(GraphFixtures.value("x"), source);
        source.clear();

        assertAll(
                () -> assertThat(candidate.path()).hasSize(1),
                () -> assertThatThrownBy(candidate.path()::clear)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(candidate).isEqualTo(new Candidate<>(
                        GraphFixtures.value("x"),
                        List.of(new ResolutionStep<>(
                                new ScopeId(0), GraphFixtures.Label.PARENT, new ScopeId(1))))));
    }

    @Test
    @DisplayName("candidates reject null components and null path elements")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        final List<ResolutionStep<GraphFixtures.Label>> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Candidate<GraphFixtures.Decl, GraphFixtures.Label>(null, List.of()))
                        .withMessage("symbol"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Candidate<GraphFixtures.Decl, GraphFixtures.Label>(
                                GraphFixtures.value("x"), null))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Candidate<>(GraphFixtures.value("x"), withNull)));
    }

    @Test
    @DisplayName("candidate string rendering stops after sixteen path steps")
    void boundsToString() {
        final List<ResolutionStep<GraphFixtures.Label>> path = new ArrayList<>();
        for (int index = 0; index < 10_000; index++) {
            path.add(new ResolutionStep<>(
                    new ScopeId(index), GraphFixtures.Label.PARENT, new ScopeId(index + 1)));
        }
        final Candidate<GraphFixtures.Decl, GraphFixtures.Label> candidate =
                new Candidate<>(GraphFixtures.value("x"), path);

        assertThat(candidate.toString())
                .contains("0 -PARENT-> 1")
                .contains("15 -PARENT-> 16")
                .contains("... 9984 more]")
                .doesNotContain("16 -PARENT-> 17");
    }

    @Test
    @DisplayName("candidate string rendering propagates a symbol failure unchanged")
    void propagatesSymbolToStringFailure() {
        final IllegalStateException failure = new IllegalStateException("symbol text failed");
        final ThrowingSymbol symbol = new ThrowingSymbol(failure);
        final Candidate<ThrowingSymbol, GraphFixtures.Label> candidate = new Candidate<>(symbol, List.of());

        assertThatThrownBy(candidate::toString).isSameAs(failure);
    }

    /**
     * Symbol whose debug conversion throws a chosen exception.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingSymbol implements de.splatgames.aether.nodes.analysis.Symbol {

        /**
         * Failure propagated by {@link #toString()}.
         */
        private final IllegalStateException failure;

        /**
         * Captures the failure instance.
         *
         * @param failure the failure to throw
         */
        private ThrowingSymbol(@NotNull final IllegalStateException failure) {
            this.failure = failure;
        }

        /**
         * Returns a fixed valid name.
         *
         * @return {@code x}
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.analysis.Name name() {
            return de.splatgames.aether.nodes.analysis.Name.of("x");
        }

        /**
         * Returns the value namespace.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.analysis.Namespace namespace() {
            return GraphFixtures.Ns.VALUE;
        }

        /**
         * Throws the captured failure.
         *
         * @return no value
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public String toString() {
            throw this.failure;
        }
    }
}
