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

package de.splatgames.aether.nodes.syntax.edit;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies canonical and adversarial syntax trees for editor tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditFixtures {

    /**
     * Registry owning all fixture kinds.
     */
    @NotNull
    static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    static final SyntaxKind FILE = REGISTRY.register("edit-test", "FILE", KindSpec.node());

    /**
     * Configuration entry kind.
     */
    @NotNull
    static final SyntaxKind ENTRY = REGISTRY.register("edit-test", "ENTRY", KindSpec.node());

    /**
     * Value wrapper kind.
     */
    @NotNull
    static final SyntaxKind VALUE = REGISTRY.register("edit-test", "VALUE", KindSpec.node());

    /**
     * General nested-list kind.
     */
    @NotNull
    static final SyntaxKind LIST = REGISTRY.register("edit-test", "LIST", KindSpec.node());

    /**
     * Zero-width error node kind.
     */
    @NotNull
    static final SyntaxKind ERROR_NODE = REGISTRY.register("edit-test", "ERROR_NODE", KindSpec.errorNode());

    /**
     * Identifier token kind.
     */
    @NotNull
    static final SyntaxKind IDENT = REGISTRY.register("edit-test", "IDENT", KindSpec.token());

    /**
     * Equals token kind.
     */
    @NotNull
    static final SyntaxKind EQ = REGISTRY.register("edit-test", "EQ", KindSpec.fixed("="));

    /**
     * Integer token kind.
     */
    @NotNull
    static final SyntaxKind INT = REGISTRY.register("edit-test", "INT", KindSpec.token());

    /**
     * End-of-file token kind.
     */
    @NotNull
    static final SyntaxKind EOF = REGISTRY.register("edit-test", "EOF", KindSpec.eof());

    /**
     * Whitespace trivia kind.
     */
    @NotNull
    static final SyntaxKind WHITESPACE = REGISTRY.register("edit-test", "WHITESPACE", KindSpec.trivia());

    /**
     * Comment trivia kind.
     */
    @NotNull
    static final SyntaxKind COMMENT = REGISTRY.register("edit-test", "COMMENT", KindSpec.comment());

    /**
     * Newline trivia kind.
     */
    @NotNull
    static final SyntaxKind NEWLINE = REGISTRY.register("edit-test", "NEWLINE", KindSpec.trivia());

    /**
     * Prevents construction of the fixture container.
     */
    private EditFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the detached canonical tree for {@code a = 1 # c\nb = 2\n}.
     *
     * @return detached canonical tree
     */
    @NotNull
    static SyntaxTree config() {
        return SyntaxTree.detached(configGreen());
    }

    /**
     * Builds the canonical tree attached to source unit zero.
     *
     * @return attached canonical tree
     */
    @NotNull
    static SyntaxTree attached() {
        return SyntaxTree.of(configGreen(), SourceId.of(0));
    }

    /**
     * Builds the canonical green root with two entries and an end-of-file token.
     *
     * @return canonical green root
     */
    @NotNull
    private static GreenNode configGreen() {
        final GreenCache cache = GreenCache.create();
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia comment = new GreenTrivia(COMMENT, "# c");
        final GreenTrivia newline = new GreenTrivia(NEWLINE, "\n");
        final GreenNode first = cache.node(ENTRY, List.of(
                cache.token(IDENT, "a", List.of(), List.of(space)),
                cache.token(EQ, "=", List.of(), List.of(space)),
                cache.node(VALUE, List.of(
                        cache.token(INT, "1", List.of(), List.of(space, comment, newline))))));
        final GreenNode second = cache.node(ENTRY, List.of(
                cache.token(IDENT, "b", List.of(), List.of(space)),
                cache.token(EQ, "=", List.of(), List.of(space)),
                cache.node(VALUE, List.of(
                        cache.token(INT, "2", List.of(), List.of(newline))))));
        return cache.node(FILE, List.of(first, second, cache.token(EOF, "", List.of(), List.of())));
    }

    /**
     * Builds a source-attached chain with one identifier under the requested number of list nodes.
     *
     * @param depth non-negative list-wrapper count
     * @return attached deep tree whose text is {@code x}
     */
    @NotNull
    static SyntaxTree deepChain(final int depth) {
        GreenElement element = GreenToken.of(IDENT, "x");
        for (int level = 0; level < depth; level++) {
            element = GreenNode.of(LIST, List.of(element));
        }
        return SyntaxTree.of((GreenNode) element, SourceId.of(0));
    }

    /**
     * Builds two distinct empty error nodes after a five-unit prefix.
     *
     * @return attached tree with adjacent zero-width siblings at offset five
     */
    @NotNull
    static SyntaxTree zeroWidthSiblings() {
        return SyntaxTree.of(GreenNode.of(FILE, List.of(
                GreenToken.of(IDENT, "abcde"),
                GreenNode.of(ERROR_NODE, List.of()),
                GreenNode.of(ERROR_NODE, List.of()),
                GreenToken.of(IDENT, "z"))), SourceId.of(0));
    }

    /**
     * Builds a nested-parent insertion ordering fixture for {@code a b}.
     *
     * @return attached file containing a list and one following identifier
     */
    @NotNull
    static SyntaxTree twoParents() {
        final GreenToken first = GreenToken.of(IDENT, "a")
                .withTrailingTrivia(List.of(new GreenTrivia(WHITESPACE, " ")));
        return SyntaxTree.of(GreenNode.of(FILE, List.of(
                GreenNode.of(LIST, List.of(first)),
                GreenToken.of(IDENT, "b"))), SourceId.of(0));
    }

    /**
     * Builds a wide attached root for cancellation tests.
     *
     * @param count number of one-unit identifier children
     * @return attached wide tree
     */
    @NotNull
    static SyntaxTree wide(final int count) {
        final List<GreenElement> children = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            children.add(GreenToken.of(IDENT, "x"));
        }
        return SyntaxTree.of(GreenNode.of(FILE, children), SourceId.of(0));
    }

    /**
     * Returns every red element in preorder, including the root.
     *
     * @param tree tree to enumerate
     * @return immutable element list
     */
    @NotNull
    static List<SyntaxElement> elements(@NotNull final SyntaxTree tree) {
        final List<SyntaxElement> result = new ArrayList<>();
        tree.root().preorderWithTokens().forEach(event -> {
            if (event instanceof de.splatgames.aether.nodes.tree.WalkEvent.Enter<SyntaxElement> enter) {
                result.add(enter.node());
            }
        });
        return List.copyOf(result);
    }

    /**
     * Applies start-sorted non-overlapping text edits from last to first.
     *
     * @param text original text
     * @param edits edits over original coordinates
     * @return transformed text
     */
    @NotNull
    static String apply(@NotNull final String text, @NotNull final List<TextEdit> edits) {
        String result = text;
        for (int index = edits.size() - 1; index >= 0; index--) {
            final TextEdit edit = edits.get(index);
            result = result.substring(0, edit.span().start())
                    + edit.replacement()
                    + result.substring(edit.span().end());
        }
        return result;
    }
}
