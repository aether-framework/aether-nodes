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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Function;

/**
 * Implements both public policy factories without imposing equality or hashing on namespace objects.
 *
 * <p>The namespace function is intentionally not cached: a language owns namespace identity and equality semantics.
 * Instances are immutable and thread-safe when their function is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkPolicy implements HygienePolicy {

    /**
     * Table that allocated known context rows.
     */
    @NotNull
    private final HygieneTable table;

    /**
     * Language-owned normalization selector.
     */
    @NotNull
    private final Function<Object, ContextNormalization> perNamespace;

    /**
     * Bounded factory label used by {@link #toString()}.
     */
    @NotNull
    private final String label;

    /**
     * Creates one immutable policy.
     *
     * @param table the context table
     * @param perNamespace the normalization selector
     * @param label the bounded factory label
     * @throws NullPointerException if an argument is {@code null}
     */
    MarkPolicy(@NotNull final HygieneTable table,
            @NotNull final Function<Object, ContextNormalization> perNamespace,
            @NotNull final String label) {
        this.table = Objects.requireNonNull(table, "table");
        this.perNamespace = Objects.requireNonNull(perNamespace, "perNamespace");
        this.label = Objects.requireNonNull(label, "label");
    }

    /**
     * Normalizes one context after selecting the namespace rule.
     *
     * @param context any syntax-context integer
     * @param namespace the language-defined namespace
     * @return root, the exact context, or a cached mark normalization
     * @throws NullPointerException if {@code namespace} is {@code null} or the selector returns {@code null}
     */
    @Override
    @Contract(pure = true)
    public int normalize(final int context, @NotNull final Object namespace) {
        Objects.requireNonNull(namespace, "namespace");
        if (context == SyntaxContext.ROOT) {
            return SyntaxContext.ROOT;
        }
        final ContextNormalization normalization = this.perNamespace.apply(namespace);
        if (normalization == null) {
            throw new NullPointerException("perNamespace returned null for " + namespace);
        }
        return switch (normalization) {
            case IGNORE -> SyntaxContext.ROOT;
            case EXACT -> context;
            case OPAQUE, SEMI_OPAQUE -> this.table.normalizeLenient(context, normalization);
        };
    }

    /**
     * Returns the bounded public factory label.
     *
     * @return {@code HygienePolicy.marks} or {@code HygienePolicy.mixedSite}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.label;
    }
}
