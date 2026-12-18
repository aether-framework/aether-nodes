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

package de.splatgames.aether.nodes.kit.lines.shape;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies entry-syntax defaults, validation, snapshots and stable representations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntrySyntaxTest {

    @Test
    @DisplayName("delimiters creates rejecting defaults and copies its varargs")
    void createsDelimiterDefaults() {
        final String[] delimiters = {"=", ":"};
        final EntrySyntax syntax = EntrySyntax.delimiters(delimiters);
        delimiters[0] = "->";

        assertAll(
                () -> assertThat(syntax.delimiterList()).containsExactly("=", ":"),
                () -> assertThat(syntax.bareKeys()).isSameAs(EntrySyntax.BareKeys.REJECT),
                () -> assertThat(syntax.emptyKeys()).isSameAs(EntrySyntax.EmptyKeys.REJECT),
                () -> assertThat(syntax.quoteChars()).isEmpty(),
                () -> assertThat(syntax.hasQuoteEscape()).isFalse(),
                () -> assertThat(syntax.inlineComments()).isNull(),
                () -> assertThat(syntax.rejectsContinuedBareKeys()).isFalse(),
                () -> assertThatThrownBy(() -> syntax.delimiterList().add(";"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("delimiter declarations reject empty line-breaking duplicate and absent tokens")
    void rejectsInvalidDelimiters() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.delimiters())
                        .withMessage("at least one delimiter is required"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().delimiter(""))
                        .withMessageContaining("\"\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().delimiter("=\n"))
                        .withMessageContaining("=\\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().delimiter("\r="))
                        .withMessageContaining("\\r="),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().delimiter("=").delimiter("="))
                        .withMessageContaining("\"=\""),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> EntrySyntax.builder().build())
                        .withMessageContaining("at least one delimiter"),
                () -> assertThat(EntrySyntax.delimiters(" ").delimiterList()).containsExactly(" "));
    }

    @Test
    @DisplayName("quote declarations reject duplicate whitespace line breaks and surrogates")
    void rejectsInvalidQuotes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\"\""))
                        .withMessageContaining("duplicate"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes(" ")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\t")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\n")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\r")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\uD800")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes("\uDC00")));
    }

    @Test
    @DisplayName("quote escapes reject line breaks surrogates and configured quote characters")
    void rejectsInvalidQuoteEscapes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quoteEscape('\n')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quoteEscape('\r')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quoteEscape('\uD800')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EntrySyntax.builder().quoteEscape('\uDC00')),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> EntrySyntax.builder()
                                .delimiter("=")
                                .quotes("\"")
                                .quoteEscape('"')
                                .build())
                        .withMessageContaining("differ"));
    }

    @Test
    @DisplayName("an inline comment prefix cannot equal a delimiter")
    void rejectsAmbiguousInlinePrefix() {
        final CommentSyntax comments = CommentSyntax.builder()
                .inlineComment("#", CommentSyntax.InlineRule.ANYWHERE)
                .build();

        assertThatIllegalStateException()
                .isThrownBy(() -> EntrySyntax.builder()
                        .delimiter("#")
                        .inlineComments(comments)
                        .build())
                .withMessageContaining("\"#\"");
    }

    @Test
    @DisplayName("quote escape without quotes is legal and observable")
    void allowsInactiveQuoteEscape() {
        final EntrySyntax syntax = EntrySyntax.builder().delimiter("=").quoteEscape(' ').build();

        assertAll(
                () -> assertThat(syntax.quoteChars()).isEmpty(),
                () -> assertThat(syntax.hasQuoteEscape()).isTrue(),
                () -> assertThat(syntax.quoteEscape()).isEqualTo(' '));
    }

    @Test
    @DisplayName("quoteEscape rejects a syntax without a configured escape")
    void rejectsAbsentQuoteEscapeAccess() {
        final EntrySyntax syntax = EntrySyntax.delimiters("=");

        assertThatIllegalStateException()
                .isThrownBy(syntax::quoteEscape)
                .withMessage("the entry syntax has no quote escape");
    }

    @Test
    @DisplayName("builders are reusable snapshots and toBuilder copies every setting")
    void createsReusableSnapshots() {
        final CommentSyntax comments = CommentSyntax.builder()
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final EntrySyntax.Builder builder = EntrySyntax.builder()
                .delimiter("=")
                .delimiter(":")
                .bareKeys(EntrySyntax.BareKeys.ALLOW)
                .emptyKeys(EntrySyntax.EmptyKeys.ALLOW)
                .quotes("\"'")
                .quoteEscape('\\')
                .inlineComments(comments)
                .rejectContinuedBareKeys(true);
        final EntrySyntax first = builder.build();
        final EntrySyntax second = builder.quotes("").build();
        final EntrySyntax copied = first.toBuilder().build();

        assertAll(
                () -> assertThat(first).isNotSameAs(copied).isEqualTo(copied),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(-79_717_437),
                () -> assertThat(first.toString()).isEqualTo(
                        "EntrySyntax[delimiters=[\"=\", \":\"], bareKeys=ALLOW, emptyKeys=ALLOW, "
                                + "quotes=\"\\\"'\", quoteEscape=\"\\\\\", "
                                + "inlineComments=CommentSyntax[line=[], inline=[\"#\" AFTER_WHITESPACE]], "
                                + "rejectContinuedBareKeys=true]"));
    }

    @Test
    @DisplayName("reference settings reject null with the public parameter name")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.delimiters((String[]) null))
                        .withMessage("delimiters"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.delimiters("=", null))
                        .withMessage("delimiters[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.builder().delimiter(null))
                        .withMessage("delimiter"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.builder().bareKeys(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.builder().emptyKeys(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.builder().quotes(null))
                        .withMessage("quoteChars"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EntrySyntax.builder().inlineComments(null))
                        .withMessage("comments"));
    }

    @Test
    @DisplayName("different delimiter snapshots retain distinct structural hashes")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(EntrySyntax.delimiters("delimiter-" + index).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }
}
