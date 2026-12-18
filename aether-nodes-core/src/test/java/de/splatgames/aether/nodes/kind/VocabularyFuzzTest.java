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

package de.splatgames.aether.nodes.kind;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;

/**
 * Fuzzes zero-allocation keyword lookup against a literal linear-scan oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VocabularyFuzzTest {

    /**
     * Supplies representative keyword characters, surrogate halves and distracting text.
     */
    private static final char[] ALPHABET = {
            'A', 'a', 'B', 'l', 'e', 't', 'i', 'n', 'o', 'r', 'x', 'v', 's', '\uD83D', '\uDE00'
    };

    /**
     * Stores keyword kinds in deterministic registration order for the linear oracle.
     */
    @NotNull
    private static final SyntaxKind[] KEYWORDS;

    /**
     * Stores the immutable vocabulary queried by every fuzz invocation.
     */
    @NotNull
    private static final Vocabulary VOCABULARY;

    static {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind eof = registry.register("role", "EOF", KindSpec.eof());
        final SyntaxKind errorToken = registry.register("role", "UNKNOWN", KindSpec.errorToken());
        final SyntaxKind errorNode = registry.register("role", "ERROR", KindSpec.errorNode());
        KEYWORDS = new SyntaxKind[]{
                registry.register("word", "AA", KindSpec.keyword("Aa")),
                registry.register("word", "BB", KindSpec.keyword("BB")),
                registry.register("word", "LET", KindSpec.keyword("let")),
                registry.register("word", "IN", KindSpec.keyword("in")),
                registry.register("word", "OR", KindSpec.keyword("or")),
                registry.register("word", "FACE", KindSpec.keyword("😀")),
                registry.register("word", "X", KindSpec.keyword("x"))
        };
        registry.register("word", "VERSION", KindSpec.contextual("version"));
        VOCABULARY = Vocabulary.builder(registry)
                .eof(eof)
                .errorToken(errorToken)
                .errorNode(errorNode)
                .build();
    }

    @FuzzTest
    @DisplayName("keyword lookup agrees with a linear scan for arbitrary UTF-16 regions")
    void keywordLookupAgreesWithLinearScan(@NotNull final FuzzedDataProvider data) {
        final boolean requestInRange = data.consumeBoolean();
        final int startChoice = data.consumeInt();
        final int endChoice = data.consumeInt();
        final StringBuilder value = new StringBuilder(Math.min(data.remainingBytes(), 256));
        while (data.remainingBytes() > 0 && value.length() < 256) {
            value.append(data.consumeBoolean() ? data.pickValue(ALPHABET) : data.consumeChar());
        }
        final String text = value.toString();
        final int start;
        final int end;
        if (requestInRange) {
            start = Math.floorMod(startChoice, text.length() + 1);
            end = start + Math.floorMod(endChoice, text.length() - start + 1);
        } else if ((startChoice & 1) == 0) {
            start = -1 - Math.floorMod(startChoice, text.length() + 1);
            end = 0;
        } else {
            start = 0;
            end = text.length() + 1 + Math.floorMod(endChoice, 256);
        }
        if (!requestInRange) {
            assertThatIndexOutOfBoundsException()
                    .isThrownBy(() -> VOCABULARY.keyword(text, start, end));
            return;
        }

        SyntaxKind expected = null;
        final int length = end - start;
        for (final SyntaxKind keyword : KEYWORDS) {
            final String fixedText = keyword.fixedText();
            if (fixedText != null && fixedText.length() == length
                    && text.regionMatches(start, fixedText, 0, length)) {
                expected = keyword;
                break;
            }
        }
        final SyntaxKind actual = VOCABULARY.keyword(text, start, end);
        if (actual != expected) {
            throw new AssertionError("keyword table disagrees with linear scan");
        }
    }
}
