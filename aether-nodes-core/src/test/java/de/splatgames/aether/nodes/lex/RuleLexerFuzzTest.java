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

package de.splatgames.aether.nodes.lex;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the complete rule set across arbitrary UTF-16 ranges and token budgets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuleLexerFuzzTest {

    /**
     * Maximum generated UTF-16 length per regression or fuzz invocation.
     */
    private static final int MAX_TEXT_LENGTH = 256;

    /**
     * Every diagnostic code legitimately produced by this lexer and its driver limits.
     */
    @NotNull
    private static final Set<DiagnosticCode> EXPECTED_CODES = Set.of(
            LexCodes.UNEXPECTED_CHARACTER,
            LexCodes.UNTERMINATED,
            LexCodes.MALFORMED_NUMBER,
            LexCodes.TOO_MANY_TOKENS);

    /**
     * Immutable lexer exercising every built-in rule category at once.
     */
    @NotNull
    private static final Lexer LEXER = RuleLexer.builder(RuleKind.KINDS.vocabulary())
            .punctuation()
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                    RuleKind.kind(RuleKind.IDENT))
            .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
            .newlines(RuleKind.kind(RuleKind.NEWLINE))
            .lineComment("#", RuleKind.kind(RuleKind.LINE_COMMENT))
            .blockComment("/*", "*/", true, RuleKind.kind(RuleKind.BLOCK_COMMENT))
            .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
            .number(NumberShape.decimalInteger()
                            .withSeparator('_')
                            .withRadixPrefixes()
                            .withFraction()
                            .withExponent()
                            .withSuffixes("L", "u8"),
                    RuleKind.kind(RuleKind.NUMBER))
            .custom(CharClass.of("@"), cx -> {
                cx.advance();
                return RuleKind.kind(RuleKind.IDENT);
            })
            .build();

    @FuzzTest
    @DisplayName("arbitrary text, ranges and budgets preserve lossless deterministic rule-lexer invariants")
    void ruleLexingPreservesInvariants(@NotNull final FuzzedDataProvider data) {
        final String text = TokenizerFuzzTest.arbitraryText(data, MAX_TEXT_LENGTH);
        final SourceUnit unit = RuleKind.unit(text);
        final int first = data.consumeInt(0, text.length());
        final int second = data.consumeInt(0, text.length());
        final int start = Math.min(first, second);
        final int end = Math.max(first, second);
        final int maximumBudget = Math.max(1, Math.min(64, end - start + 1));
        final LexOptions options = LexOptions.defaults()
                .withRange(start, end)
                .withMaxTokens(data.consumeInt(1, maximumBudget))
                .withLookahead(true)
                .withContractPolicy(GrammarBugPolicy.THROW);

        final TokenBuffer firstRun = Tokenizer.tokenize(
                unit, RuleKind.KINDS.vocabulary(), LEXER, options);
        final TokenBuffer secondRun = Tokenizer.tokenize(
                unit, RuleKind.KINDS.vocabulary(), LEXER, options);

        TokenizerFuzzTest.assertBufferInvariants(firstRun, text.substring(start, end));
        TokenizerFuzzTest.assertBufferInvariants(secondRun, text.substring(start, end));
        TokenizerFuzzTest.assertEquivalent(firstRun, secondRun);
        for (final Diagnostic diagnostic : firstRun.diagnostics()) {
            assertThat(diagnostic.code()).isIn(EXPECTED_CODES);
            assertThat(diagnostic.code()).isNotSameAs(LexCodes.LEXER_CONTRACT_VIOLATED);
        }
    }
}
