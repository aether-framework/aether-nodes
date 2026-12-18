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

package de.splatgames.aether.nodes.syntax.anchor;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies stable-anchor trees and focused edge-case shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AnchorFixtures {

    /**
     * Registry owning every fixture kind.
     */
    @NotNull
    static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    static final SyntaxKind FILE = REGISTRY.register("anchor", "FILE", KindSpec.node());

    /**
     * Named section item kind.
     */
    @NotNull
    static final SyntaxKind SECTION = REGISTRY.register("anchor", "SECTION", KindSpec.node());

    /**
     * Named entry item kind.
     */
    @NotNull
    static final SyntaxKind ENTRY = REGISTRY.register("anchor", "ENTRY", KindSpec.node());

    /**
     * Non-item list and deep-chain kind.
     */
    @NotNull
    static final SyntaxKind LIST = REGISTRY.register("anchor", "LIST", KindSpec.node());

    /**
     * Non-item wrapper kind.
     */
    @NotNull
    static final SyntaxKind WRAP = REGISTRY.register("anchor", "WRAP", KindSpec.node());

    /**
     * Zero-width error item kind.
     */
    @NotNull
    static final SyntaxKind ERROR_NODE = REGISTRY.register("anchor", "ERROR_NODE", KindSpec.errorNode());

    /**
     * Identifier and name token kind.
     */
    @NotNull
    static final SyntaxKind IDENT = REGISTRY.register("anchor", "IDENT", KindSpec.token());

    /**
     * Integer value token kind.
     */
    @NotNull
    static final SyntaxKind INT = REGISTRY.register("anchor", "INT", KindSpec.token());

    /**
     * End-of-input token kind.
     */
    @NotNull
    static final SyntaxKind EOF = REGISTRY.register("anchor", "EOF", KindSpec.eof());

    /**
     * Whitespace and comment-like trivia kind.
     */
    @NotNull
    static final SyntaxKind WHITESPACE = REGISTRY.register("anchor", "WHITESPACE", KindSpec.trivia());

    /**
     * Prevents construction of the fixture container.
     */
    private AnchorFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds two named sections, with duplicate {@code port} entries in the second section.
     *
     * @return a detached configuration tree
     */
    @NotNull
    static SyntaxTree config() {
        final GreenNode main = GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "main"),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "local")))));
        final GreenNode server = GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "server"),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port"), GreenToken.of(INT, "80"))),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port"), GreenToken.of(INT, "443")))));
        return SyntaxTree.detached(GreenNode.of(FILE, List.of(main, server, GreenToken.of(EOF, ""))));
    }

    /**
     * Builds a zero-width file containing only its end-of-input token.
     *
     * @return a detached empty file tree
     */
    @NotNull
    static SyntaxTree empty() {
        return SyntaxTree.detached(GreenNode.of(FILE, List.of(GreenToken.of(EOF, ""))));
    }

    /**
     * Builds two nested section nodes with the same kind, text and complete range.
     *
     * @return a detached wrapper tree
     */
    @NotNull
    static SyntaxTree wrappers() {
        final GreenNode inner = GreenNode.of(SECTION, List.of(GreenToken.of(IDENT, "same")));
        final GreenNode outer = GreenNode.of(SECTION, List.of(inner));
        return SyntaxTree.detached(GreenNode.of(FILE, List.of(outer)));
    }

    /**
     * Builds two interned zero-width error nodes under separate zero-width wrappers.
     *
     * @return a detached zero-width tree
     */
    @NotNull
    static SyntaxTree zeroWidth() {
        final GreenCache cache = GreenCache.create();
        final GreenNode emptyError = cache.node(ERROR_NODE, List.of());
        final GreenNode first = cache.node(WRAP, List.of(emptyError));
        final GreenNode second = cache.node(WRAP, List.of(emptyError));
        return SyntaxTree.detached(cache.node(FILE, List.of(first, second)));
    }

    /**
     * Builds an exact-depth chain whose every node has kind {@link #LIST}.
     *
     * @param depth the positive number of list nodes
     * @return a detached zero-width deep item chain
     * @throws IllegalArgumentException if {@code depth} is not positive
     */
    @NotNull
    static SyntaxTree deepItems(final int depth) {
        if (depth <= 0) {
            throw new IllegalArgumentException("depth must be positive: " + depth);
        }
        final GreenCache cache = GreenCache.create();
        GreenElement element = cache.node(LIST, List.of());
        for (int level = 1; level < depth; level++) {
            element = cache.node(LIST, List.of(element));
        }
        return SyntaxTree.detached((GreenNode) element);
    }

    /**
     * Builds the same item structure and token text as {@link #config()} with trivia around item names.
     *
     * @return a detached configuration tree containing additional trivia
     */
    @NotNull
    static SyntaxTree trivia() {
        final GreenTrivia leading = new GreenTrivia(WHITESPACE, " /* before */ ");
        final GreenTrivia trailing = new GreenTrivia(WHITESPACE, " /* after */ ");
        final GreenNode main = GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "main", List.of(leading), List.of(trailing)),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "host", List.of(leading), List.of(trailing)),
                        GreenToken.of(IDENT, "local")))));
        final GreenNode server = GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "server", List.of(leading), List.of(trailing)),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "port", List.of(leading), List.of(trailing)),
                        GreenToken.of(INT, "80"))),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "port", List.of(leading), List.of(trailing)),
                        GreenToken.of(INT, "443")))));
        return SyntaxTree.detached(GreenNode.of(FILE, List.of(main, server, GreenToken.of(EOF, ""))));
    }
}
