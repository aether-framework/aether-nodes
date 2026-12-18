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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BAD;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.COMMENT;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;

/**
 * Fuzzes valid builder operation streams for losslessness and deterministic structure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenBuilderFuzzTest {

    @FuzzTest
    @DisplayName("valid generated operation streams build lossless equivalent trees")
    void buildsLosslessTrees(@NotNull final FuzzedDataProvider data) {
        final GreenBuilder first = GreenBuilder.create();
        final GreenBuilder second = GreenBuilder.create();
        final StringBuilder expected = new StringBuilder();
        boolean expectedError = false;
        first.startNode(LIST);
        second.startNode(LIST);
        final int tokenCount = data.consumeInt(0, 32);
        for (int index = 0; index < tokenCount; index++) {
            final boolean wrapped = data.consumeBoolean();
            if (wrapped) {
                first.startNode(BINARY);
                second.startNode(BINARY);
            }
            final SyntaxKind kind = data.consumeBoolean() ? BAD : NUMBER;
            final String text = data.consumeString(16);
            final List<GreenTrivia> leading = trivia(data);
            final List<GreenTrivia> trailing = trivia(data);
            first.token(kind, text, leading, trailing);
            second.token(kind, text, leading, trailing);
            appendTrivia(expected, leading);
            expected.append(text);
            appendTrivia(expected, trailing);
            expectedError |= kind.isError();
            if (wrapped) {
                first.finishNode();
                second.finishNode();
            }
        }
        first.finishNode();
        second.finishNode();
        final GreenNode firstRoot = first.finish();
        final GreenNode secondRoot = second.finish();

        if (!firstRoot.text().contentEquals(expected)) {
            throw new AssertionError("builder text is not lossless");
        }
        if (firstRoot.textLength() != expected.length()) {
            throw new AssertionError("builder text length disagrees with expected text");
        }
        if (firstRoot.containsError() != expectedError) {
            throw new AssertionError("builder error flag disagrees with appended kinds");
        }
        if (!firstRoot.isEquivalentTo(secondRoot)) {
            throw new AssertionError("replaying operations produced a different structure");
        }
        if (firstRoot.toString().contains("\n") || firstRoot.toString().contains("\r")) {
            throw new AssertionError("builder result rendering contains a line terminator");
        }
    }

    /**
     * Generates either no trivia or one guaranteed non-empty piece.
     *
     * @param data the remaining fuzz input
     * @return immutable trivia in document order
     */
    @NotNull
    private static List<GreenTrivia> trivia(@NotNull final FuzzedDataProvider data) {
        if (!data.consumeBoolean()) {
            return List.of();
        }
        final SyntaxKind kind = data.consumeBoolean() ? COMMENT : WHITESPACE;
        return List.of(new GreenTrivia(kind, " " + data.consumeString(8)));
    }

    /**
     * Appends exact texts from one generated trivia sequence.
     *
     * @param out the expected-text accumulator
     * @param trivia trivia in document order
     */
    private static void appendTrivia(@NotNull final StringBuilder out, @NotNull final List<GreenTrivia> trivia) {
        for (final GreenTrivia piece : trivia) {
            out.append(piece.text());
        }
    }
}
