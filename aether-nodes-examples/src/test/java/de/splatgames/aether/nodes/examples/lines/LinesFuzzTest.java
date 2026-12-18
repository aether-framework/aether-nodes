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

package de.splatgames.aether.nodes.examples.lines;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Fuzzes lossless parsing, total record replay and empty-input classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LinesFuzzTest {

    @FuzzTest
    @DisplayName("all bounded line-language strings parse losslessly and replay to a record document")
    void parseIsLosslessAndTotal(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 4_096) {
            return;
        }

        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<fuzz>", text);
        final SyntaxTree tree = Objects.requireNonNull(result.value());
        final TokenBuffer tokens = Objects.requireNonNull(result.tokens());
        final boolean expectedEmpty = !hasSignificantToken(tokens) && !result.hasErrors();
        final LineAst ast = LineConfigLanguage.parseAst(text);

        assertAll(
                () -> assertEquals(text, tree.text()),
                () -> assertEquals(expectedEmpty, result.status() == InputStatus.EMPTY),
                () -> assertNotNull(ast));
    }

    /**
     * Reports whether a token buffer contains any non-trivia, non-EOF token.
     *
     * @param tokens complete token buffer
     * @return whether a significant token occurs
     */
    private static boolean hasSignificantToken(@NotNull final TokenBuffer tokens) {
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.kind(index).isTrivia() && !tokens.kind(index).isEof()) {
                return true;
            }
        }
        return false;
    }
}
