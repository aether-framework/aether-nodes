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
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies comment-prefix configuration, matching, equality and defensive copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentSyntaxTest {

    @Test
    @DisplayName("lineComments preserves declaration order and declares no inline prefix")
    void createsLineOnlySyntax() {
        final CommentSyntax syntax = CommentSyntax.lineComments("#", ";");

        assertAll(
                () -> assertThat(syntax.lineCommentPrefixes()).containsExactly("#", ";"),
                () -> assertThat(syntax.inlineCommentPrefixes()).isEmpty(),
                () -> assertThatThrownBy(() -> syntax.lineCommentPrefixes().add("//"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("full-line matching chooses the longest prefix without crossing the supplied end")
    void findsLongestBoundedPrefix() {
        final CommentSyntax syntax = CommentSyntax.lineComments("#", "#!");

        assertAll(
                () -> assertThat(syntax.lineCommentPrefixLength("#!x", 0, 3)).isEqualTo(2),
                () -> assertThat(syntax.lineCommentPrefixLength("#!x", 0, 1)).isEqualTo(1),
                () -> assertThat(syntax.lineCommentPrefixLength("x#", 1, 2)).isEqualTo(1),
                () -> assertThat(syntax.lineCommentPrefixLength("#", 1, 1)).isZero(),
                () -> assertThat(syntax.lineCommentPrefixLength("x", 0, 1)).isZero());
    }

    @Test
    @DisplayName("comment-line recognition skips spaces and tabs but not content")
    void recognizesIndentedCommentLines() {
        final CommentSyntax syntax = CommentSyntax.lineComments("#");

        assertAll(
                () -> assertThat(syntax.isCommentLine("  \t# x", 0, 6)).isTrue(),
                () -> assertThat(syntax.isCommentLine("   ", 0, 3)).isFalse(),
                () -> assertThat(syntax.isCommentLine("x # y", 0, 5)).isFalse(),
                () -> assertThat(syntax.isCommentLine("x  # y", 3, 6)).isTrue());
    }

    @Test
    @DisplayName("inline matching applies placement rules and chooses the longest prefix")
    void findsInlineCommentsByPlacementAndLength() {
        final CommentSyntax syntax = CommentSyntax.builder()
                .lineComment("!")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .inlineComment("##", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .inlineComment(";", CommentSyntax.InlineRule.ANYWHERE)
                .build();

        assertAll(
                () -> assertThat(syntax.inlineCommentPrefixLength("##x", 0, 3)).isEqualTo(2),
                () -> assertThat(syntax.inlineCommentPrefixLength("x ##y", 2, 5)).isEqualTo(2),
                () -> assertThat(syntax.inlineCommentPrefixLength("x\t#y", 2, 4)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentPrefixLength("x\n#y", 2, 4)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentPrefixLength("x\r#y", 2, 4)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentPrefixLength("x=#y", 2, 4)).isZero(),
                () -> assertThat(syntax.inlineCommentPrefixLength("x;y", 1, 3)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentPrefixLength("##x", 0, 1)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentPrefixLength("!x", 0, 2)).isZero());
    }

    @Test
    @DisplayName("inline scanning returns the first match or the supplied end")
    void scansForFirstInlineComment() {
        final CommentSyntax syntax = CommentSyntax.builder()
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .inlineComment(";", CommentSyntax.InlineRule.ANYWHERE)
                .build();

        assertAll(
                () -> assertThat(syntax.inlineCommentStart("k = v #c", 0, 8)).isEqualTo(6),
                () -> assertThat(syntax.inlineCommentStart("k=#c", 0, 4)).isEqualTo(4),
                () -> assertThat(syntax.inlineCommentStart("a;b", 0, 3)).isEqualTo(1),
                () -> assertThat(syntax.inlineCommentStart("x #", 2, 3)).isEqualTo(2),
                () -> assertThat(syntax.inlineCommentStart("#", 1, 1)).isEqualTo(1));
    }

    @Test
    @DisplayName("matching operations validate their bounded source regions")
    void rejectsInvalidBounds() {
        final CommentSyntax syntax = CommentSyntax.lineComments("#");

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.lineCommentPrefixLength("x", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.lineCommentPrefixLength("x", 1, 0)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.lineCommentPrefixLength("x", 0, 2)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.isCommentLine("x", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.isCommentLine("x", 0, 2)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.inlineCommentPrefixLength("x", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.inlineCommentPrefixLength("x", 1, 0)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.inlineCommentStart("x", 0, 2)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> syntax.inlineCommentStart("x", 1, 0)));
    }

    @Test
    @DisplayName("empty line-breaking and duplicate prefixes are rejected when declared")
    void rejectsInvalidPrefixes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentSyntax.lineComments(""))
                        .withMessageContaining("\"\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentSyntax.lineComments("\n"))
                        .withMessageContaining("\\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentSyntax.lineComments("a\rb"))
                        .withMessageContaining("a\\rb"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentSyntax.builder().lineComment("#").lineComment("#"))
                        .withMessageContaining("\"#\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentSyntax.builder()
                                .inlineComment("#", CommentSyntax.InlineRule.ANYWHERE)
                                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE))
                        .withMessageContaining("\"#\""));
    }

    @Test
    @DisplayName("one prefix may be declared once in each list with an accessible inline rule")
    void allowsPrefixAcrossLists() {
        final CommentSyntax syntax = CommentSyntax.builder()
                .lineComment("#")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();

        assertAll(
                () -> assertThat(syntax.lineCommentPrefixes()).containsExactly("#"),
                () -> assertThat(syntax.inlineCommentPrefixes()).containsExactly("#"),
                () -> assertThat(syntax.inlineRule("#"))
                        .isSameAs(CommentSyntax.InlineRule.AFTER_WHITESPACE));
    }

    @Test
    @DisplayName("an undeclared inline prefix is rejected with its escaped spelling")
    void rejectsUndeclaredInlineRuleQuery() {
        final CommentSyntax syntax = CommentSyntax.builder().build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> syntax.inlineRule("\u200B"))
                .withMessageContaining("\\u{200B}");
    }

    @Test
    @DisplayName("a successful build consumes the builder")
    void rejectsBuilderUseAfterBuild() {
        final CommentSyntax.Builder builder = CommentSyntax.builder().lineComment("#");
        final CommentSyntax built = builder.build();

        assertAll(
                () -> assertThat(built.lineCommentPrefixes()).containsExactly("#"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.lineComment(";")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.inlineComment(
                        "//", CommentSyntax.InlineRule.ANYWHERE)),
                () -> assertThatIllegalStateException().isThrownBy(builder::build));
    }

    @Test
    @DisplayName("lineComments copies its varargs array")
    void copiesVarargs() {
        final String[] prefixes = {"#", ";"};
        final CommentSyntax syntax = CommentSyntax.lineComments(prefixes);

        prefixes[0] = "//";

        assertThat(syntax.lineCommentPrefixes()).containsExactly("#", ";");
    }

    @Test
    @DisplayName("all reference parameters reject null with the parameter name")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.lineComments((String[]) null))
                        .withMessage("prefixes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.lineComments("#", null))
                        .withMessage("prefixes[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder().lineComment(null))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder().inlineComment(
                                null, CommentSyntax.InlineRule.ANYWHERE))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder().inlineComment("#", null))
                        .withMessage("rule"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder().build().inlineRule(null))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.lineComments("#")
                                .lineCommentPrefixLength(null, 0, 0))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.lineComments("#").isCommentLine(null, 0, 0))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder()
                                .inlineComment("#", CommentSyntax.InlineRule.ANYWHERE)
                                .build()
                                .inlineCommentPrefixLength(null, 0, 0))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentSyntax.builder()
                                .inlineComment("#", CommentSyntax.InlineRule.ANYWHERE)
                                .build()
                                .inlineCommentStart(null, 0, 0))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("ordered declarations and rule ordinals determine equality and a stable hash")
    void comparesAndHashesStructurally() {
        final CommentSyntax first = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final CommentSyntax equal = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final CommentSyntax differentRule = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment("#", CommentSyntax.InlineRule.ANYWHERE)
                .build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.hashCode()).isEqualTo(1_778_925_542),
                () -> assertThat(first).isNotEqualTo(differentRule),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentRule.hashCode()),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("comments"));
    }

    @Test
    @DisplayName("single-prefix hashes distinguish a dense declaration set")
    void distributesSinglePrefixHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(CommentSyntax.lineComments("prefix-" + index).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("summary text preserves order and visibly escapes invisible prefixes")
    void summarizesWithEscapes() {
        final CommentSyntax syntax = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment("\u200B", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();

        assertThat(syntax.toString()).isEqualTo(
                "CommentSyntax[line=[\"#\", \";\"], inline=[\"\\u{200B}\" AFTER_WHITESPACE]]");
    }
}
