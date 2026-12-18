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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies one canonical positioned syntax tree and focused edge-case roots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxFixtures {

    /**
     * Registry owning every fixture kind.
     */
    @NotNull
    static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    static final SyntaxKind FILE = REGISTRY.register("test", "FILE", KindSpec.node());

    /**
     * Configuration entry kind.
     */
    @NotNull
    static final SyntaxKind ENTRY = REGISTRY.register("test", "ENTRY", KindSpec.node());

    /**
     * Configuration value wrapper kind.
     */
    @NotNull
    static final SyntaxKind VALUE = REGISTRY.register("test", "VALUE", KindSpec.node());

    /**
     * Generic list kind used by deep and empty fixtures.
     */
    @NotNull
    static final SyntaxKind LIST = REGISTRY.register("test", "LIST", KindSpec.node());

    /**
     * Generic wrapper kind used to distinguish zero-width parents.
     */
    @NotNull
    static final SyntaxKind WRAP = REGISTRY.register("test", "WRAP", KindSpec.node());

    /**
     * Error-node kind used by zero-width fixtures.
     */
    @NotNull
    static final SyntaxKind ERROR_NODE = REGISTRY.register("test", "ERROR_NODE", KindSpec.errorNode());

    /**
     * Identifier token kind.
     */
    @NotNull
    static final SyntaxKind IDENT = REGISTRY.register("test", "IDENT", KindSpec.token());

    /**
     * Equals-sign token kind.
     */
    @NotNull
    static final SyntaxKind EQ = REGISTRY.register("test", "EQ", KindSpec.fixed("="));

    /**
     * Integer token kind.
     */
    @NotNull
    static final SyntaxKind INT = REGISTRY.register("test", "INT", KindSpec.token());

    /**
     * Error-token kind.
     */
    @NotNull
    static final SyntaxKind BAD = REGISTRY.register("test", "BAD", KindSpec.errorToken());

    /**
     * End-of-file token kind.
     */
    @NotNull
    static final SyntaxKind EOF = REGISTRY.register("test", "EOF", KindSpec.eof());

    /**
     * Whitespace trivia kind.
     */
    @NotNull
    static final SyntaxKind WHITESPACE = REGISTRY.register("test", "WHITESPACE", KindSpec.trivia());

    /**
     * Comment trivia kind.
     */
    @NotNull
    static final SyntaxKind COMMENT = REGISTRY.register("test", "COMMENT", KindSpec.comment());

    /**
     * Newline trivia kind.
     */
    @NotNull
    static final SyntaxKind NEWLINE = REGISTRY.register("test", "NEWLINE", KindSpec.trivia());

    /**
     * Prevents construction of the fixture container.
     */
    private SyntaxFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the canonical two-entry configuration tree with interned green values.
     *
     * @return a detached tree for {@code a = 1 # c\nb = 2\n}
     */
    @NotNull
    static SyntaxTree config() {
        final GreenCache cache = GreenCache.create();
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia comment = new GreenTrivia(COMMENT, "# c");
        final GreenTrivia newline = new GreenTrivia(NEWLINE, "\n");

        final GreenToken firstIdent = cache.token(IDENT, "a", List.of(), List.of(space));
        final GreenToken firstEquals = cache.token(EQ, "=", List.of(), List.of(space));
        final GreenToken firstInteger = cache.token(INT, "1", List.of(), List.of(space, comment, newline));
        final GreenNode firstValue = cache.node(VALUE, List.of(firstInteger));
        final GreenNode firstEntry = cache.node(ENTRY, List.of(firstIdent, firstEquals, firstValue));

        final GreenToken secondIdent = cache.token(IDENT, "b", List.of(), List.of(space));
        final GreenToken secondEquals = cache.token(EQ, "=", List.of(), List.of(space));
        final GreenToken secondInteger = cache.token(INT, "2", List.of(), List.of(newline));
        final GreenNode secondValue = cache.node(VALUE, List.of(secondInteger));
        final GreenNode secondEntry = cache.node(ENTRY, List.of(secondIdent, secondEquals, secondValue));
        final GreenToken eof = cache.token(EOF, "", List.of(), List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(firstEntry, secondEntry, eof)));
    }

    /**
     * Builds an empty file that still carries a zero-width end-of-file token.
     *
     * @return a detached zero-width file tree
     */
    @NotNull
    static SyntaxTree empty() {
        final GreenCache cache = GreenCache.create();
        final GreenToken eof = cache.token(EOF, "", List.of(), List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(eof)));
    }

    /**
     * Builds a file whose only text is leading trivia on its end-of-file token.
     *
     * @return a detached tree for {@code # c\n}
     */
    @NotNull
    static SyntaxTree commentOnly() {
        final GreenCache cache = GreenCache.create();
        final GreenToken eof = cache.token(
                EOF,
                "",
                List.of(new GreenTrivia(COMMENT, "# c"), new GreenTrivia(NEWLINE, "\n")),
                List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(eof)));
    }

    /**
     * Builds a one-token tree wrapped in the requested number of list nodes.
     *
     * @param depth the non-negative number of list wrappers
     * @return a detached deep tree whose text is {@code x}
     */
    @NotNull
    static SyntaxTree deepChain(final int depth) {
        final GreenCache cache = GreenCache.create();
        GreenElement element = cache.token(IDENT, "x", List.of(), List.of());
        for (int level = 0; level < depth; level++) {
            element = cache.node(LIST, List.of(element));
        }
        return SyntaxTree.detached((GreenNode) element);
    }
}
