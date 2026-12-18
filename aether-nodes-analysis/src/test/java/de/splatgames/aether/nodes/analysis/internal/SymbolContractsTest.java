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

package de.splatgames.aether.nodes.analysis.internal;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared symbol and hygiene contract validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolContractsTest {

    @Test
    @DisplayName("null symbol accessors fail with the implementation type and accessor name")
    void rejectsNullSymbolAccessors() {
        final NullSymbol symbol = new NullSymbol();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> SymbolContracts.requireName(symbol))
                        .withMessage(NullSymbol.class.getName() + " returned null from name()"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> SymbolContracts.requireNamespace(symbol))
                        .withMessage(NullSymbol.class.getName() + " returned null from namespace()"));
    }

    @Test
    @DisplayName("hidden callback descriptions use the stable lambda word")
    void describesLambdaWithoutRuntimeIdentity() {
        final Hygiene hygiene = (context, namespace) -> context;

        assertThat(SymbolContracts.describe(hygiene)).isEqualTo("lambda");
    }

    @Test
    @DisplayName("hygiene policies cannot move the root syntax context")
    void rejectsRootMovingHygiene() {
        final Hygiene hygiene = (context, namespace) -> 5;

        assertThatIllegalStateException()
                .isThrownBy(() -> SymbolContracts.normalizeContext(hygiene, 0, TestNamespace.VALUE))
                .withMessage("hygiene lambda maps the root context to 5 in namespace VALUE");
    }

    @Test
    @DisplayName("the no-hygiene identity skips syntax-context callbacks")
    void skipsContextUnderNoHygiene() {
        final ThrowingContextSymbol symbol = new ThrowingContextSymbol();

        assertThat(SymbolContracts.normalizedSymbolContext(
                Hygiene.NONE, symbol, TestNamespace.VALUE)).isZero();
    }

    /**
     * Namespace used by contract tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TestNamespace implements Namespace {
        /**
         * Ordinary value namespace.
         */
        VALUE
    }

    /**
     * Symbol violating both required accessor contracts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullSymbol implements Symbol {

        /**
         * Creates the stateless violating fixture.
         */
        private NullSymbol() {
        }

        /**
         * Violates the symbol contract.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public Name name() {
            return null;
        }

        /**
         * Violates the symbol contract.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public Namespace namespace() {
            return null;
        }
    }

    /**
     * Valid symbol whose syntax-context accessor must remain untouched.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingContextSymbol implements Symbol {

        /**
         * Creates the stateless fixture.
         */
        private ThrowingContextSymbol() {
        }

        /**
         * Returns the valid declaration name.
         *
         * @return {@code x}
         */
        @NotNull
        @Override
        public Name name() {
            return Name.of("x");
        }

        /**
         * Returns the value namespace.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return TestNamespace.VALUE;
        }

        /**
         * Fails if the no-hygiene path invokes the accessor.
         *
         * @return no value
         * @throws AssertionError always
         */
        @Override
        public int syntaxContext() {
            throw new AssertionError("syntaxContext called");
        }
    }
}
