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

package de.splatgames.aether.nodes.analysis.scope;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies symbols, namespaces and hygiene policies shared by scope tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopeFixtures {

    /**
     * Preserves every syntax context.
     */
    @NotNull
    static final Hygiene IDENTITY = (context, namespace) -> context;

    /**
     * Makes type declarations transparent while preserving other contexts.
     */
    @NotNull
    static final Hygiene TRANSPARENT_ITEMS = (context, namespace) -> namespace == Ns.TYPE ? 0 : context;

    /**
     * Violates the hygiene contract by moving the root context.
     */
    @NotNull
    static final Hygiene BROKEN = (context, namespace) -> 5;

    /**
     * Prevents construction of the fixture container.
     */
    private ScopeFixtures() {
    }

    /**
     * Creates a root-context symbol from literal components.
     *
     * @param text the symbol text
     * @param namespace the symbol namespace
     * @param tag the test-only identity tag
     * @return the fixture symbol
     */
    @NotNull
    static Sym symbol(@NotNull final String text, @NotNull final Ns namespace, @NotNull final String tag) {
        return new Sym(Name.of(text), namespace, 0, tag);
    }

    /**
     * Creates a symbol in an explicit syntax context.
     *
     * @param text the symbol text
     * @param namespace the symbol namespace
     * @param context the syntax context
     * @param tag the test-only identity tag
     * @return the fixture symbol
     */
    @NotNull
    static Sym symbol(@NotNull final String text,
            @NotNull final Ns namespace,
            final int context,
            @NotNull final String tag) {
        return new Sym(Name.of(text), namespace, context, tag);
    }

    /**
     * Namespaces used by scope contract tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ns implements Namespace {
        /**
         * Ordinary value names.
         */
        VALUE,

        /**
         * Ordinary type names.
         */
        TYPE,

        /**
         * Overloadable function names.
         */
        FUNCTION {
            /**
             * Enables overload sets for function fixtures.
             *
             * @return {@code true}
             */
            @Override
            public boolean allowsOverloads() {
                return true;
            }
        },

        /**
         * Macro names used by hygiene tests.
         */
        MACRO
    }

    /**
     * Immutable test symbol distinguished by a tag even when lookup coordinates match.
     *
     * @param name the lookup name
     * @param namespace the lookup namespace
     * @param syntaxContext the unnormalized syntax context
     * @param tag the test-only identity tag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sym(@NotNull Name name,
            @NotNull Ns namespace,
            int syntaxContext,
            @NotNull String tag) implements Symbol {
    }
}
