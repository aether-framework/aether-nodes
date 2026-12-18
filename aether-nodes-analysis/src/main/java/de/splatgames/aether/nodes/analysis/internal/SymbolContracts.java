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
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Centralises symbol, namespace and hygiene contract checks used by analysis implementations.
 *
 * <p>The methods preserve one failure vocabulary across lexical scopes, persistent environments, diagnostics and scope
 * graphs. The no-hygiene path deliberately avoids reading a symbol's syntax context or invoking the hygiene callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SymbolContracts {

    /**
     * Prevents construction of the static contract container.
     */
    private SymbolContracts() {
    }

    /**
     * Reads and validates a symbol name once.
     *
     * @param symbol the symbol to inspect
     * @return the non-null name
     * @throws NullPointerException if {@code symbol} is {@code null}
     * @throws IllegalStateException if the accessor returns {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Name requireName(@NotNull final Symbol symbol) {
        if (symbol == null) {
            throw new NullPointerException("symbol");
        }
        final Name name = symbol.name();
        if (name == null) {
            throw new IllegalStateException(describe(symbol) + " returned null from name()");
        }
        return name;
    }

    /**
     * Reads and validates a symbol namespace once.
     *
     * @param symbol the symbol to inspect
     * @return the non-null namespace
     * @throws NullPointerException if {@code symbol} is {@code null}
     * @throws IllegalStateException if the accessor returns {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Namespace requireNamespace(@NotNull final Symbol symbol) {
        if (symbol == null) {
            throw new NullPointerException("symbol");
        }
        final Namespace namespace = symbol.namespace();
        if (namespace == null) {
            throw new IllegalStateException(describe(symbol) + " returned null from namespace()");
        }
        return namespace;
    }

    /**
     * Computes a declaration's normalized context while preserving the no-hygiene fast path.
     *
     * @param hygiene the normalization policy
     * @param symbol the validated symbol
     * @param namespace the cached namespace
     * @return the normalized context, or {@link SyntaxContext#ROOT} when hygiene is disabled
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the policy maps the root context away from the root
     */
    @Contract(pure = true)
    public static int normalizedSymbolContext(@NotNull final Hygiene hygiene,
            @NotNull final Symbol symbol,
            @NotNull final Namespace namespace) {
        if (hygiene == null) {
            throw new NullPointerException("hygiene");
        }
        if (symbol == null) {
            throw new NullPointerException("symbol");
        }
        if (namespace == null) {
            throw new NullPointerException("namespace");
        }
        if (hygiene == Hygiene.NONE) {
            return SyntaxContext.ROOT;
        }
        return normalizeContext(hygiene, symbol.syntaxContext(), namespace);
    }

    /**
     * Normalizes a lookup context and rejects a policy that moves the root.
     *
     * @param hygiene the normalization policy
     * @param syntaxContext the original syntax context
     * @param namespace the lookup namespace
     * @return the normalized context, or {@link SyntaxContext#ROOT} when hygiene is disabled
     * @throws NullPointerException if {@code hygiene} or {@code namespace} is {@code null}
     * @throws IllegalStateException if the policy maps the root context away from the root
     */
    @Contract(pure = true)
    public static int normalizeContext(@NotNull final Hygiene hygiene,
            final int syntaxContext,
            @NotNull final Namespace namespace) {
        if (hygiene == null) {
            throw new NullPointerException("hygiene");
        }
        if (namespace == null) {
            throw new NullPointerException("namespace");
        }
        if (hygiene == Hygiene.NONE) {
            return SyntaxContext.ROOT;
        }
        final int normalized = hygiene.normalize(syntaxContext, namespace);
        if (syntaxContext == SyntaxContext.ROOT && normalized != SyntaxContext.ROOT) {
            throw new IllegalStateException(
                    "hygiene " + describe(hygiene) + " maps the root context to " + normalized
                            + " in namespace " + namespace.name());
        }
        return normalized;
    }

    /**
     * Compares namespaces with identity as a fast path and equality as the contract.
     *
     * @param left one namespace
     * @param right the other namespace
     * @return whether the namespaces are equal
     * @throws NullPointerException if either namespace is {@code null}
     */
    @Contract(pure = true)
    public static boolean sameNamespace(@NotNull final Namespace left, @NotNull final Namespace right) {
        if (left == null) {
            throw new NullPointerException("left");
        }
        if (right == null) {
            throw new NullPointerException("right");
        }
        return left == right || left.equals(right);
    }

    /**
     * Produces a deterministic implementation description for contract failures.
     *
     * @param value the implementation object
     * @return {@code lambda} for a hidden class, otherwise its binary class name
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String describe(@NotNull final Object value) {
        if (value == null) {
            throw new NullPointerException("value");
        }
        final Class<?> type = value.getClass();
        return type.isHidden() ? "lambda" : type.getName();
    }
}
