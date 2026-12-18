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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.GreenBuilder;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies complete immutable green-tree examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GreenTreeSnippets {

    /**
     * Owns the snippet kinds without global state.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * Numeric literal token kind.
     */
    @NotNull
    private static final SyntaxKind NUMBER = REGISTRY.register("green", "NUMBER", KindSpec.token());

    /**
     * Addition token kind.
     */
    @NotNull
    private static final SyntaxKind PLUS = REGISTRY.register("green", "PLUS", KindSpec.fixed("+"));

    /**
     * Whitespace trivia kind.
     */
    @NotNull
    private static final SyntaxKind WHITESPACE = REGISTRY.register("green", "WHITESPACE", KindSpec.trivia());

    /**
     * Binary-expression node kind.
     */
    @NotNull
    private static final SyntaxKind BINARY = REGISTRY.register("green", "BINARY", KindSpec.node());

    /**
     * Generic list node kind.
     */
    @NotNull
    private static final SyntaxKind LIST = REGISTRY.register("green", "LIST", KindSpec.node());

    /**
     * Prevents construction of the snippet container.
     */
    private GreenTreeSnippets() {
    }

    /**
     * Creates a token whose full text includes exact leading and trailing trivia.
     *
     * @return documented full text, token text, total length and leading length
     */
    @NotNull
    public static @Unmodifiable List<Object> greenTokenTrivia() {
        // @formatter:off
        // @start region="greenTokenTrivia"
        final GreenToken token = GreenToken.of(
                NUMBER,
                "42",
                List.of(new GreenTrivia(WHITESPACE, " ")),
                List.of(new GreenTrivia(WHITESPACE, "\n")));
        final List<Object> result = List.of(
                token.text(), token.tokenText(), token.textLength(), token.leadingLength());
        // [" 42\n", "42", 4, 1]
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Builds one lossless expression root in document order.
     *
     * @return documented root text and direct child count
     */
    @NotNull
    public static @Unmodifiable List<Object> greenBuildTree() {
        // @formatter:off
        // @start region="greenBuildTree"
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(BINARY);
        builder.token(NUMBER, "1");
        builder.token(
                PLUS,
                "+",
                List.of(new GreenTrivia(WHITESPACE, " ")),
                List.of(new GreenTrivia(WHITESPACE, " ")));
        builder.token(NUMBER, "2");
        builder.finishNode();
        final GreenNode root = builder.finish();
        final List<Object> result = List.of(root.text(), root.childCount());
        // ["1 + 2", 3]
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Wraps an already emitted left operand after recognizing its operator.
     *
     * @return documented root text and direct child count
     */
    @NotNull
    public static @Unmodifiable List<Object> greenPrecede() {
        // @formatter:off
        // @start region="greenPrecede"
        final GreenBuilder builder = GreenBuilder.create();
        final GreenBuilder.Checkpoint left = builder.checkpoint();
        builder.token(NUMBER, "1");
        builder.token(PLUS, "+");
        builder.startNodeAt(left, BINARY);
        builder.token(NUMBER, "2");
        builder.finishNode();
        final GreenNode root = builder.finish();
        final List<Object> result = List.of(root.text(), root.childCount());
        // ["1+2", 3]
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Contrasts eligible small-node identity sharing with a structurally equivalent wide node.
     *
     * @return small identity, wide identity and wide structural-equivalence results
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    public static @Unmodifiable List<Boolean> greenShareSubtrees() {
        // @formatter:off
        // @start region="greenShareSubtrees"
        final GreenCache cache = GreenCache.create();
        final GreenToken one = cache.token(NUMBER, "1", List.of(), List.of());
        final GreenToken plus = cache.token(PLUS, "+", List.of(), List.of());
        final GreenToken two = cache.token(NUMBER, "2", List.of(), List.of());
        final GreenNode first = cache.node(BINARY, List.of(one, plus, two));
        final GreenNode second = cache.node(BINARY, List.of(one, plus, two));
        final GreenNode wideFirst = cache.node(LIST, List.of(one, plus, two, one));
        final GreenNode wideSecond = cache.node(LIST, List.of(one, plus, two, one));
        final List<Boolean> result = List.of(
                first == second, wideFirst == wideSecond, wideFirst.isEquivalentTo(wideSecond));
        // [true, false, true]
        return result;
        // @end
        // @formatter:on
    }
}
