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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical token-line discovery independently of the preprocessing session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveLinesTest {

    @Test
    @DisplayName("splice trivia controls which embedded newlines begin logical lines")
    void computesLogicalStartsFromNonSpliceTrivia() {
        final TokenBuffer tokens = MiniCpp.tokens("a /*\n*/ # b");
        final int[] significant = significant(tokens);

        assertAll(
                () -> assertThat(DirectiveLines.logicalLineStarts(
                        tokens, significant,
                        KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.BLOCK_COMMENT)),
                        Cancellation.NONE)).containsExactly(true, false, false),
                () -> assertThat(DirectiveLines.logicalLineStarts(
                        tokens, significant,
                        KindSet.empty(MiniCpp.KINDS.registry()),
                        Cancellation.NONE)).containsExactly(true, true, false));
    }

    @Test
    @DisplayName("backslash-newline prevents a following introducer from starting a directive")
    void ignoresSplicedLineBreakBeforeIntroducer() {
        final TokenBuffer tokens = MiniCpp.tokens("b \\\n# c");
        final int[] significant = significant(tokens);
        final TokenDirectiveSyntax syntax = syntax();
        final boolean[] starts = DirectiveLines.logicalLineStarts(
                tokens, significant, syntax.spliceTrivia(), Cancellation.NONE);

        assertAll(
                () -> assertThat(starts).containsExactly(true, false, false),
                () -> assertThat(DirectiveLines.recognize(
                        tokens, significant, starts, 1, syntax, Cancellation.NONE)).isNull());
    }

    @Test
    @DisplayName("a spliced directive carries its name onto the next physical line")
    void recognizesSplicedDirectiveName() {
        final TokenBuffer tokens = MiniCpp.tokens("#\\\ndefine U 7");
        final DirectiveLines.Recognized recognized = recognize(tokens, 0);

        assertAll(
                () -> assertThat(recognized.line()).isNotNull(),
                () -> assertThat(Objects.requireNonNull(recognized.line()).name()).isEqualTo("define"),
                () -> assertThat(recognized.lineEnd()).isEqualTo(tokens.source().length()),
                () -> assertThat(recognized.resume()).isEqualTo(tokens.source().length()));
    }

    @Test
    @DisplayName("leading physical newlines set the first directive line span")
    void computesFirstDirectiveSpanAfterLeadingTrivia() {
        final TokenBuffer tokens = MiniCpp.tokens("\n\n/* before */\n#if 0\n");
        final DirectiveLines.Recognized recognized = recognize(tokens, 0);
        final DirectiveLine line = Objects.requireNonNull(recognized.line());

        assertAll(
                () -> assertThat(line.line().start()).isEqualTo(15),
                () -> assertThat(line.line().end()).isEqualTo(20),
                () -> assertThat(recognized.lineEnd()).isEqualTo(20),
                () -> assertThat(recognized.resume()).isEqualTo(21));
    }

    @Test
    @DisplayName("recognized lines expose exact physical spans and resume offsets")
    void computesLineExtents() {
        final TokenBuffer newline = MiniCpp.tokens("  #  define V 6\n");
        final DirectiveLines.Recognized first = recognize(newline, 0);
        final DirectiveLine line = Objects.requireNonNull(first.line());
        final TokenBuffer crlf = MiniCpp.tokens("#if 0\r\nx");
        final DirectiveLines.Recognized second = recognize(crlf, 0);

        assertAll(
                () -> assertThat(line.line().start()).isZero(),
                () -> assertThat(line.line().end()).isEqualTo(15),
                () -> assertThat(line.nameSpan().start()).isEqualTo(5),
                () -> assertThat(line.nameSpan().end()).isEqualTo(11),
                () -> assertThat(line.argument().start()).isEqualTo(12),
                () -> assertThat(line.argument().end()).isEqualTo(15),
                () -> assertThat(first.lineEnd()).isEqualTo(15),
                () -> assertThat(first.resume()).isEqualTo(16),
                () -> assertThat(second.lineEnd()).isEqualTo(5),
                () -> assertThat(second.resume()).isEqualTo(7));
    }

    @Test
    @DisplayName("a CRLF split across trivia tokens resumes after both terminator units")
    void resumesAfterSplitCrLf() {
        final String source = "#if 0 //c\r\nx\r\n#endif";
        final TokenBuffer tokens = TokenBuffer.builder(
                        SourceMap.create().addRoot(SourceText.of("split.c", source)), MiniCpp.VOCABULARY)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH), 0, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), 1, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE), 3, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), 4, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE), 5, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.LINE_COMMENT), 6, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.NEWLINE), 10, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), 11, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.NEWLINE), 12, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH), 14, 0)
                .add(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), 15, 0)
                .build(source.length());
        final int[] significant = significant(tokens);
        final DirectiveLines.Recognized recognized = Objects.requireNonNull(DirectiveLines.recognize(
                tokens, significant, new boolean[] {true, false, false, true, true, true}, 0,
                syntax(), Cancellation.NONE));

        assertAll(
                () -> assertThat(recognized.lineEnd()).isEqualTo(9),
                () -> assertThat(recognized.resume()).isEqualTo(11));
    }

    @Test
    @DisplayName("last and null directives preserve their complete physical line boundary")
    void recognizesUnitEndAndNullDirectives() {
        final TokenBuffer finalLine = MiniCpp.tokens("#define X 1");
        final DirectiveLines.Recognized complete = recognize(finalLine, 0);
        final TokenBuffer bare = MiniCpp.tokens("#\nnext");
        final DirectiveLines.Recognized bareNull = recognize(bare, 0);
        final TokenBuffer commented = MiniCpp.tokens("# /* c */\nnext");
        final DirectiveLines.Recognized commentedNull = recognize(commented, 0);

        assertAll(
                () -> assertThat(complete.lineEnd()).isEqualTo(finalLine.source().length()),
                () -> assertThat(complete.resume()).isEqualTo(finalLine.source().length()),
                () -> assertThat(bareNull.isNullDirective()).isTrue(),
                () -> assertThat(bareNull.lineEnd()).isEqualTo(1),
                () -> assertThat(bareNull.resume()).isEqualTo(2),
                () -> assertThat(commentedNull.isNullDirective()).isTrue(),
                () -> assertThat(commentedNull.lineEnd()).isEqualTo(9),
                () -> assertThat(commentedNull.resume()).isEqualTo(10));
    }

    /**
     * Recognizes the directive at the first significant token.
     *
     * @param tokens tokenized fixture input
     * @param ordinal significant ordinal to recognize
     * @return recognized directive metadata
     */
    @NotNull
    private static DirectiveLines.Recognized recognize(@NotNull final TokenBuffer tokens, final int ordinal) {
        final int[] significant = significant(tokens);
        final TokenDirectiveSyntax syntax = syntax();
        final boolean[] starts = DirectiveLines.logicalLineStarts(
                tokens, significant, syntax.spliceTrivia(), Cancellation.NONE);
        return Objects.requireNonNull(DirectiveLines.recognize(
                tokens, significant, starts, ordinal, syntax, Cancellation.NONE));
    }

    /**
     * Creates the fixture directive syntax.
     *
     * @return syntax with C-like splice trivia
     */
    @NotNull
    private static TokenDirectiveSyntax syntax() {
        return TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH))
                .withSpliceTrivia(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.SPLICE),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.BLOCK_COMMENT)));
    }

    /**
     * Collects all significant raw token indices before EOF.
     *
     * @param tokens source token buffer
     * @return significant raw indices
     */
    private static int @NotNull [] significant(@NotNull final TokenBuffer tokens) {
        int count = 0;
        for (int raw = 0; raw < tokens.size() - 1; raw++) {
            if (!tokens.kind(raw).isTrivia()) {
                count++;
            }
        }
        final int[] result = new int[count];
        int ordinal = 0;
        for (int raw = 0; raw < tokens.size() - 1; raw++) {
            if (!tokens.kind(raw).isTrivia()) {
                result[ordinal++] = raw;
            }
        }
        return result;
    }
}
