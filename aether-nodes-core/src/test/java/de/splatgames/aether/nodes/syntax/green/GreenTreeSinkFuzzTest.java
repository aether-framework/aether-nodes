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

package de.splatgames.aether.nodes.syntax.green;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;

import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;

/**
 * Fuzzes valid parser event programs and arbitrary trivia-policy split results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkFuzzTest {

    /**
     * Maximum generated source symbols per regression input.
     */
    private static final int MAX_SOURCE_SYMBOLS = 256;

    /**
     * Small lexical alphabet covering trivia, comments, punctuation and astral text.
     */
    @NotNull
    private static final String[] SYMBOLS = {
            "a", "b", "=", "1", " ", "\n", "\r", "#", "x", "😀", ">", "/"
    };

    @FuzzTest
    @DisplayName("valid parser event programs build deterministic lossless trees")
    void buildsLosslessTrees(@NotNull final FuzzedDataProvider data) {
        final String source = source(data.consumeBytes(MAX_SOURCE_SYMBOLS));
        final byte[] shape = data.consumeRemainingAsBytes();
        final TokenBuffer tokens = SinkFixtures.tokens(source);
        final ParseEvents events = events(tokens, shape);
        final TriviaPolicy policy = policy(shape.length == 0 ? 0 : Byte.toUnsignedInt(shape[0]));

        final SyntaxTree first = events.replay(GreenTreeSink.builder(tokens).triviaPolicy(policy).build());
        final SyntaxTree second = events.replay(GreenTreeSink.builder(tokens).triviaPolicy(policy).build());

        if (!first.text().equals(source)) {
            throw new AssertionError("sink tree did not reproduce source text");
        }
        if (!SyntaxVerifier.verify(first, tokens).isEmpty()) {
            throw new AssertionError("sink tree failed lossless verification");
        }
        if (!SyntaxDump.indented(first.root()).equals(SyntaxDump.indented(second.root()))) {
            throw new AssertionError("identical event replay produced different dumps");
        }
    }

    @FuzzTest
    @DisplayName("arbitrary policy integers either reject the split or preserve a verified lossless tree")
    void rejectsInvalidPolicies(@NotNull final FuzzedDataProvider data) {
        final int split = data.consumeInt();
        final String source = source(data.consumeBytes(MAX_SOURCE_SYMBOLS));
        final byte[] shape = data.consumeRemainingAsBytes();
        final TokenBuffer tokens = SinkFixtures.tokens(source);
        final ParseEvents events = events(tokens, shape);
        final SyntaxTree tree;
        try {
            tree = events.replay(GreenTreeSink.builder(tokens).triviaPolicy(_ -> split).build());
        } catch (final IllegalStateException expected) {
            return;
        }

        if (!tree.text().equals(source)) {
            throw new AssertionError("accepted policy split lost source text");
        }
        if (!SyntaxVerifier.verify(tree, tokens).isEmpty()) {
            throw new AssertionError("accepted policy split failed verification");
        }
    }

    /**
     * Maps arbitrary bytes to a bounded source over the fixture lexer alphabet.
     *
     * @param bytes bounded fuzz bytes
     * @return generated source text
     */
    @NotNull
    private static String source(@NotNull final byte[] bytes) {
        final StringBuilder result = new StringBuilder(bytes.length);
        for (final byte value : bytes) {
            result.append(SYMBOLS[Byte.toUnsignedInt(value) % SYMBOLS.length]);
        }
        return result.toString();
    }

    /**
     * Records a valid randomly nested event program while consuming every significant token.
     *
     * @param tokens complete raw token buffer
     * @param shape bytes selecting wrapper counts and kinds
     * @return finalized parser events
     */
    @NotNull
    private static ParseEvents events(@NotNull final TokenBuffer tokens, @NotNull final byte[] shape) {
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        int operation = 0;
        while (!parser.atEof()) {
            final int selector = shape.length == 0 ? operation : Byte.toUnsignedInt(shape[operation % shape.length]);
            final int wrappers = selector % 4;
            final List<Marker> open = new ArrayList<>(wrappers);
            for (int depth = 0; depth < wrappers; depth++) {
                open.add(parser.open());
            }
            parser.bump();
            for (int depth = open.size() - 1; depth >= 0; depth--) {
                open.get(depth).complete(kind((selector & 4) == 0 ? TestKind.ENTRY : TestKind.ERROR_NODE));
            }
            operation++;
        }
        root.complete(kind(TestKind.ROOT));
        return parser.finish();
    }

    /**
     * Chooses one built-in trivia policy from an unsigned selector.
     *
     * @param selector the policy selector
     * @return an immutable policy
     */
    @NotNull
    private static TriviaPolicy policy(final int selector) {
        return switch (selector % 4) {
            case 0 -> TriviaPolicy.sameLine();
            case 1 -> TriviaPolicy.sameLine(KindSet.of(kind(TestKind.DOC)));
            case 2 -> TriviaPolicy.sameLine(KindSet.of(kind(TestKind.COMMENT)));
            default -> TriviaPolicy.allLeading();
        };
    }
}
