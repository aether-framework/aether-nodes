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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies comment document layouts independently from the formatter driver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentDocsTest {

    @Test
    @DisplayName("one retained LF, CRLF or CR terminator is removed before leading layout recreates it")
    void removesOneRetainedTrailingTerminator() {
        assertAll(
                () -> assertThat(printRetainedLeading("# c\n")).isEqualTo("# c\nx"),
                () -> assertThat(printRetainedLeading("# c\r\n")).isEqualTo("# c\nx"),
                () -> assertThat(printRetainedLeading("# c\r")).isEqualTo("# c\nx"),
                () -> assertThat(printRetainedLeading("# c\n\n")).isEqualTo("# c\n\nx"));
    }

    @Test
    @DisplayName("a same-line trailing comment forces a grouped following item onto the next line")
    void trailingLineCommentBreaksParentGroup() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1 # c\nb = 2");
        final CommentMap comments = comments(tree);
        final Doc trailing = CommentDocs.trailing(List.of(comments.all().getFirst()), 1, cadence());
        final Doc document = Docs.concat(
                Docs.group(Docs.text("a = 1"), trailing, Docs.line(), Docs.text("b = 2")),
                Docs.hardLine());

        assertThat(DocPrinter.defaults().print(document)).isEqualTo("a = 1 # c\nb = 2\n");
    }

    @Test
    @DisplayName("an own-line trailing comment preserves one blank line and active indentation")
    void ownLineTrailingCommentKeepsBlankLine() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1\n\n# tail\n");
        final CommentMap comments = comments(tree);
        final Doc trailing = CommentDocs.trailing(comments.all(), 1, cadence());
        final Doc document = Docs.concat(
                Docs.indent(Docs.hardLine(), Docs.concat(Docs.text("a = 1"), trailing)),
                Docs.hardLine());

        assertThat(DocPrinter.defaults().print(document))
                .isEqualTo("\n    a = 1\n\n    # tail\n");
    }

    @Test
    @DisplayName("a same-line leading block comment keeps one space before following code")
    void leadingBlockCommentKeepsInlineLayout() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = /* c */ 1");
        final SyntaxNode literal = tree.root().firstChild().firstChild();
        final CommentMap comments = comments(tree);
        final Doc leading = CommentDocs.leading(comments.leading(literal), 1, cadence());

        assertThat(DocPrinter.defaults().print(Docs.concat(Docs.text("a = "), leading, Docs.text("1"))))
                .isEqualTo("a = /* c */ 1");
    }

    @Test
    @DisplayName("inline dangling block comments remain separated inside a flat group")
    void danglingBlockCommentsRemainInline() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = [/* a */ /* b */]");
        final SyntaxNode list = tree.root().firstChild().firstChild();
        final CommentMap comments = comments(tree);
        final Doc dangling = CommentDocs.dangling(comments.dangling(list), 1, cadence());
        final Doc document = Docs.group(
                Docs.text("["), Docs.indent(Docs.softLine(), dangling), Docs.softLine(), Docs.text("]"));

        assertThat(DocPrinter.defaults().print(document)).isEqualTo("[/* a */ /* b */]");
    }

    @Test
    @DisplayName("a dangling line comment breaks its group without ending in a line document")
    void danglingLineCommentBreaksGroup() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = [# c\n]");
        final SyntaxNode list = tree.root().firstChild().firstChild();
        final CommentMap comments = comments(tree);
        final Doc dangling = CommentDocs.dangling(comments.dangling(list), 1, cadence());
        final Doc document = Docs.group(
                Docs.text("["), Docs.indent(Docs.softLine(), dangling), Docs.softLine(), Docs.text("]"));

        assertThat(DocPrinter.defaults().print(document)).isEqualTo("[\n    # c\n]");
    }

    /**
     * Builds a hand-written tree whose comment text itself retains a terminator.
     *
     * @param commentText exact comment trivia text
     * @return printed leading comment followed by {@code x}
     */
    @NotNull
    private static String printRetainedLeading(@NotNull final String commentText) {
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(CommentTestLanguage.token(
                CommentTestLanguage.Kind.IDENT,
                "x",
                List.of(CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), commentText)),
                List.of())));
        final CommentMap comments = comments(tree);
        final Doc leading = CommentDocs.leading(comments.all(), 1, cadence());
        return DocPrinter.defaults().print(Docs.concat(leading, Docs.text("x")));
    }

    /**
     * Places every comment in a fixture tree with the default rule.
     *
     * @param tree fixture tree
     * @return complete comment map
     */
    @NotNull
    private static CommentMap comments(@NotNull final SyntaxTree tree) {
        return CommentMap.build(
                tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
    }

    /**
     * Creates and starts a no-cancellation cadence for direct internal helper calls.
     *
     * @return started cadence
     */
    @NotNull
    private static CancellationCadence cadence() {
        final CancellationCadence cadence = new CancellationCadence(Cancellation.NONE);
        cadence.start();
        return cadence;
    }
}
