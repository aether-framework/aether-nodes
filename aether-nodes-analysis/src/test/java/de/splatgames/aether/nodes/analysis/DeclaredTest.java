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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies accepted and duplicate declaration outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclaredTest {

    /**
     * Shared declaration used by constructor and pattern-switch tests.
     */
    @NotNull
    private static final TestSymbol SYMBOL = new TestSymbol(Name.of("x"), TestNamespace.VALUE, 0);

    @Test
    @DisplayName("accepted declarations retain every non-negative ordinal")
    void acceptsNonNegativeOrdinals() {
        final Declared.Ok<TestSymbol> first = new Declared.Ok<>(SYMBOL, 0);
        final Declared.Ok<TestSymbol> last = new Declared.Ok<>(SYMBOL, Integer.MAX_VALUE);

        assertAll(
                () -> assertThat(first.symbol()).isSameAs(SYMBOL),
                () -> assertThat(first.ordinal()).isZero(),
                () -> assertThat(last.ordinal()).isEqualTo(Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("accepted declarations reject null symbols and negative ordinals")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidAcceptedDeclarations() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Declared.Ok<TestSymbol>(null, 0))
                        .withMessage("symbol"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Declared.Ok<>(SYMBOL, -1))
                        .withMessage("ordinal must not be negative: -1"));
    }

    @Test
    @DisplayName("duplicate declarations reject nulls but permit identical references")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesDuplicateDeclarations() {
        final Declared.Duplicate<TestSymbol> duplicate = new Declared.Duplicate<>(SYMBOL, SYMBOL);

        assertAll(
                () -> assertThat(duplicate.rejected()).isSameAs(SYMBOL),
                () -> assertThat(duplicate.existing()).isSameAs(SYMBOL),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Declared.Duplicate<TestSymbol>(null, SYMBOL))
                        .withMessage("rejected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Declared.Duplicate<TestSymbol>(SYMBOL, null))
                        .withMessage("existing"));
    }

    @Test
    @DisplayName("the declared hierarchy has its frozen permitted set")
    void hasFrozenPermittedSet() {
        assertThat(Declared.class.getPermittedSubclasses())
                .containsExactly(Declared.Ok.class, Declared.Duplicate.class);
    }

    @Test
    @DisplayName("all declaration outcomes are covered by an exhaustive pattern switch")
    void supportsExhaustiveSwitching() {
        final Declared<TestSymbol> accepted = new Declared.Ok<>(SYMBOL, 3);
        final Declared<TestSymbol> duplicate = new Declared.Duplicate<>(SYMBOL, SYMBOL);

        final String acceptedText = switch (accepted) {
            case Declared.Ok<TestSymbol>(final TestSymbol symbol, final int ordinal) -> symbol.name() + " " + ordinal;
            case Declared.Duplicate<TestSymbol>(final TestSymbol rejected, final TestSymbol existing) ->
                    rejected.name() + " duplicates " + existing.name();
        };
        final String duplicateText = switch (duplicate) {
            case Declared.Ok<TestSymbol>(final TestSymbol symbol, final int ordinal) -> symbol.name() + " " + ordinal;
            case Declared.Duplicate<TestSymbol>(final TestSymbol rejected, final TestSymbol existing) ->
                    rejected.name() + " duplicates " + existing.name();
        };

        assertAll(
                () -> assertThat(acceptedText).isEqualTo("x 3"),
                () -> assertThat(duplicateText).isEqualTo("x duplicates x"));
    }
}
