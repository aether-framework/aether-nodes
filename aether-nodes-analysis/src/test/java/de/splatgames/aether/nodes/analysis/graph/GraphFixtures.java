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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies deterministic labels, namespaces, symbols and policies to scope-graph tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphFixtures {

    /**
     * Lexical parent edges followed by at most one import.
     */
    @NotNull
    static final ResolutionPolicy<Label> LEXICAL = ResolutionPolicy.of(
            Label.class,
            PathPattern.label(Label.PARENT).star()
                    .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
            LabelOrder.builder(Label.class)
                    .declarationsWith()
                    .tier(Label.NAMED_IMPORT)
                    .tier(Label.STAR_IMPORT)
                    .tier(Label.PARENT)
                    .build());

    /**
     * Arbitrary transitive lexical and import edges with lexical tier order.
     */
    @NotNull
    static final ResolutionPolicy<Label> TRANSITIVE = ResolutionPolicy.of(
            Label.class,
            PathPattern.anyOf(Label.PARENT, Label.NAMED_IMPORT, Label.STAR_IMPORT).star(),
            LabelOrder.builder(Label.class)
                    .declarationsWith()
                    .tier(Label.NAMED_IMPORT)
                    .tier(Label.STAR_IMPORT)
                    .tier(Label.PARENT)
                    .build());

    /**
     * Transitive star-import policy with declarations before edges.
     */
    @NotNull
    static final ResolutionPolicy<Label> I_STAR = ResolutionPolicy.of(
            Label.class,
            PathPattern.label(Label.STAR_IMPORT).star(),
            LabelOrder.builder(Label.class).tier(Label.STAR_IMPORT).build());

    /**
     * Active hygiene preserving contexts except in the context-transparent item namespace.
     */
    @NotNull
    static final Hygiene HYGIENE = (context, namespace) -> namespace == Ns.ITEM ? SyntaxContext.ROOT : context;

    /**
     * Prevents construction of the fixture container.
     */
    private GraphFixtures() {
    }

    /**
     * Creates a root-context value declaration.
     *
     * @param text the declaration name
     * @return the declaration
     */
    @NotNull
    static Decl value(@NotNull final String text) {
        return new Decl(Name.of(text), Ns.VALUE, SyntaxContext.ROOT, null);
    }

    /**
     * Creates a declaration with explicit namespace, context and optional scope body.
     *
     * @param text the declaration name
     * @param namespace the namespace
     * @param context the syntax context
     * @param body the optional body scope
     * @return the declaration
     */
    @NotNull
    static Decl declaration(@NotNull final String text,
            @NotNull final Namespace namespace,
            final int context,
            @Nullable final ScopeId body) {
        return new Decl(Name.of(text), namespace, context, body);
    }

    /**
     * Labels used by lexical and import tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Label {
        /**
         * Lexical-parent edge.
         */
        PARENT,
        /**
         * Named-import edge.
         */
        NAMED_IMPORT,
        /**
         * Star-import edge.
         */
        STAR_IMPORT
    }

    /**
     * Foreign labels used to exercise raw generic validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum OtherLabel {
        /**
         * One foreign edge label.
         */
        OTHER
    }

    /**
     * Namespace fixtures including an overload-permitting function namespace.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ns implements Namespace {
        /**
         * Ordinary value namespace.
         */
        VALUE,
        /**
         * Module namespace used by deferred imports.
         */
        MODULE,
        /**
         * Context-transparent item namespace.
         */
        ITEM,
        /**
         * Overload-permitting function namespace.
         */
        FUNCTION {
            /**
             * Allows all same-name function declarations to participate in one result.
             *
             * @return {@code true}
             */
            @Override
            public boolean allowsOverloads() {
                return true;
            }
        }
    }

    /**
     * Immutable declaration fixture with optional scope body.
     *
     * @param name the declaration name
     * @param namespace the declaration namespace
     * @param syntaxContext the hygiene context
     * @param body the optional scope body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Decl(@NotNull Name name,
            @NotNull Namespace namespace,
            int syntaxContext,
            @Nullable ScopeId body) implements Symbol {
    }
}
