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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-error value semantics and hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxErrorTest {

    @Test
    @DisplayName("accessors and compact summary expose every retained component")
    void exposesComponents() {
        final Diagnostic diagnostic = diagnostic("one");
        final SyntaxError error = new SyntaxError(diagnostic, 3, true, false, true);

        assertAll(
                () -> assertThat(error.diagnostic()).isSameAs(diagnostic),
                () -> assertThat(error.position()).isEqualTo(3),
                () -> assertThat(error.suppressed()).isTrue(),
                () -> assertThat(error.atEndOfInput()).isFalse(),
                () -> assertThat(error.fromGrammarReport()).isTrue(),
                () -> assertThat(error.toString())
                        .isEqualTo("SyntaxError[AN0203, position=3, suppressed=true]"));
    }

    @Test
    @DisplayName("equality and hashing include the diagnostic, position and three flags")
    void comparesStructurally() {
        final SyntaxError first = new SyntaxError(diagnostic("one"), 3, false, false, false);
        final SyntaxError same = new SyntaxError(diagnostic("one"), 3, false, false, false);
        final SyntaxError differentPosition = new SyntaxError(diagnostic("one"), 4, false, false, false);
        final SyntaxError differentFlag = new SyntaxError(diagnostic("one"), 3, true, false, false);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentPosition),
                () -> assertThat(first).isNotEqualTo(differentFlag),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("error"));
    }

    @Test
    @DisplayName("positions distribute hashes when one diagnostic value is shared")
    void hashesSharedDiagnosticPositionsApart() {
        final Diagnostic shared = diagnostic("same");
        final Set<Integer> hashes = new HashSet<>();
        for (int position = 0; position < 1_000; position++) {
            hashes.add(new SyntaxError(shared, position, false, false, false).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("diagnostics distribute hashes when one position is shared")
    void hashesDistinctDiagnosticsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new SyntaxError(diagnostic("value-" + index), 7, false, false, false).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("constructor rejects null diagnostics and negative positions")
    void validatesConstruction() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SyntaxError(null, 0, false, false, false))
                        .withMessage("diagnostic"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SyntaxError(diagnostic("one"), -1, false, false, false))
                        .withMessageContaining("-1"));
    }

    /**
     * Creates a coded parser diagnostic with deterministic source and message data.
     *
     * @param found the found-token text argument
     * @return a new immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final String found) {
        return Diagnostic.builder(ParseCodes.UNEXPECTED_TRAILING_INPUT,
                        ParseCodes.UNEXPECTED_TRAILING_INPUT.template().bind(Arg.text("found", found)))
                .label(Label.primary(Span.of(0, 1, 2))).build();
    }
}
