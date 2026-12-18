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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the symbol hygiene default and structural record representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolTest {

    @Test
    @DisplayName("symbols default to the root syntax context")
    void defaultsToRootSyntaxContext() {
        final Symbol symbol = new DefaultSymbol(Name.of("x"), TestNamespace.VALUE);

        assertThat(symbol.syntaxContext()).isZero();
    }

    @Test
    @DisplayName("record symbols provide structural equality")
    void recordSymbolsCompareStructurally() {
        final TestSymbol first = new TestSymbol(Name.of("x"), TestNamespace.VALUE, 4);
        final TestSymbol second = new TestSymbol(Name.of("x"), TestNamespace.VALUE, 4);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    /**
     * Leaves the hygiene accessor inherited so its root default can be observed.
     *
     * @param name the declaration name
     * @param namespace the declaration namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DefaultSymbol(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
    }
}
