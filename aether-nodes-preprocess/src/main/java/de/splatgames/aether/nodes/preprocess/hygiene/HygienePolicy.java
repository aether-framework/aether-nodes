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

import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Normalizes derived syntax contexts according to language-defined namespaces.
 *
 * <p>A policy is the preprocess implementation of the core {@link Hygiene} hook. Languages may implement the functional
 * interface directly or use {@link #marks(HygieneTable, Function)} and
 * {@link #mixedSite(HygieneTable, Predicate)}. Callers that do not use hygiene pass {@link Hygiene#NONE} rather than a
 * policy that ignores every mark.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hygienePolicyMixedSite :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
 * final SourceUnit body = sources.addSynthetic(SourceText.of("<swap>", "tmp = "), "body of swap", null);
 * final SourceUnit expansion = sources.beginExpansion(root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
 *         .hygiene(HygieneMode.MIXED_SITE)
 *         .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
 *         .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
 *         .finish();
 * final HygieneTable table = HygieneTable.create(sources);
 * final int written = table.contextOf(expansion.id(), 0);
 * final Hygiene hygiene = HygienePolicy.mixedSite(table, namespace -> namespace == Namespace.LOCAL);
 * return (hygiene.normalize(written, Namespace.LOCAL) != SyntaxContext.ROOT) + " "
 *         + (hygiene.normalize(written, Namespace.ITEM) == SyntaxContext.ROOT);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Implementations are pure, deterministic, and thread-safe. They accept every context integer, reject a null
 * namespace, map {@link de.splatgames.aether.nodes.source.hygiene.SyntaxContext#ROOT} to itself without consulting
 * namespace policy, and never throw for a non-null namespace when their language-supplied callback obeys its factory
 * contract.
 *
 * <h2>Thread safety</h2>
 * Factory-created policies are immutable and thread-safe when the supplied function or predicate is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HygieneTable
 * @see ContextNormalization
 */
@FunctionalInterface
@ApiStatus.Experimental
public interface HygienePolicy extends Hygiene {

    /**
     * Returns the binding context for a syntax context in a namespace.
     *
     * @param context any syntax-context integer
     * @param namespace the non-null language-defined namespace
     * @return the normalized binding context
     * @throws NullPointerException if {@code namespace} is {@code null}
     */
    @Override
    @Contract(pure = true)
    int normalize(final int context, @NotNull final Object namespace);

    /**
     * Creates a policy that chooses an explicit normalization for each namespace.
     *
     * <p>The function is invoked exactly once for each non-root normalization and must return a non-null constant. It
     * is not invoked for root and is not cached. The caller must make it deterministic and thread-safe.
     *
     * <p>The returned policy throws {@link NullPointerException} from
     * {@link #normalize(int, Object)} if the function returns {@code null}.
     *
     * @param table the table that allocated contexts interpreted by the policy
     * @param perNamespace the deterministic namespace-to-normalization function
     * @return a new identity-distinct policy
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static HygienePolicy marks(@NotNull final HygieneTable table,
            @NotNull final Function<Object, ContextNormalization> perNamespace) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(perNamespace, "perNamespace");
        return new MarkPolicy(table, perNamespace, "HygienePolicy.marks");
    }

    /**
     * Creates a mixed-site policy for definition-site local namespaces and call-site item namespaces.
     *
     * <p>A namespace for which the predicate returns {@code true} keeps opaque and semi-opaque marks. Every other
     * namespace keeps only opaque marks. The predicate is invoked once per non-root normalization and must be
     * deterministic and thread-safe.
     *
     * @param table the table that allocated contexts interpreted by the policy
     * @param definitionSiteNamespaces predicate selecting local- or label-like namespaces
     * @return a new identity-distinct mixed-site policy
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static HygienePolicy mixedSite(@NotNull final HygieneTable table,
            @NotNull final Predicate<Object> definitionSiteNamespaces) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(definitionSiteNamespaces, "definitionSiteNamespaces");
        final Function<Object, ContextNormalization> perNamespace = namespace ->
                definitionSiteNamespaces.test(namespace)
                        ? ContextNormalization.SEMI_OPAQUE
                        : ContextNormalization.OPAQUE;
        return new MarkPolicy(table, perNamespace, "HygienePolicy.mixedSite");
    }
}
