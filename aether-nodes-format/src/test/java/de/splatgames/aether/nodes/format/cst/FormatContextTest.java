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

import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies per-call context validation, lifecycle and source-layout helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatContextTest {

    @Test
    @DisplayName("every node and token helper rejects null during an active callback")
    void rejectsNullArguments() {
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.parent() == null) {
                final SyntaxKind kind = CommentTestLanguage.kind(CommentTestLanguage.Kind.IDENT);
                assertAll(
                        () -> assertThatThrownBy(() -> context.doc(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.docWithoutComments(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.token((SyntaxToken) null))
                                .isInstanceOf(NullPointerException.class).hasMessage("token"),
                        () -> assertThatThrownBy(() -> context.token((SyntaxNode) null, kind))
                                .isInstanceOf(NullPointerException.class).hasMessage("parent"),
                        () -> assertThatThrownBy(() -> context.token(node, null))
                                .isInstanceOf(NullPointerException.class).hasMessage("kind"),
                        () -> assertThatThrownBy(() -> context.leadingComments(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.trailingComments(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.danglingComments(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.verbatim(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.blankLinesBefore(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"),
                        () -> assertThatThrownBy(() -> context.separatorBefore(null))
                                .isInstanceOf(NullPointerException.class).hasMessage("node"));
            }
            return delegate.format(node, context);
        };

        formatter(probing).format(CommentTestLanguage.parse("a = 1"));
    }

    @Test
    @DisplayName("every syntax-element helper rejects cursors from another tree")
    void rejectsElementsFromAnotherTree() {
        final SyntaxTree other = CommentTestLanguage.parse("z = 9");
        final SyntaxNode foreignNode = other.root().firstChild();
        final SyntaxToken foreignToken = other.root().descendantTokens().iterator().next();
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.parent() == null) {
                final SyntaxKind kind = CommentTestLanguage.kind(CommentTestLanguage.Kind.IDENT);
                assertAll(
                        () -> assertForeign(() -> context.doc(foreignNode)),
                        () -> assertForeign(() -> context.docWithoutComments(foreignNode)),
                        () -> assertForeign(() -> context.token(foreignToken)),
                        () -> assertForeign(() -> context.token(foreignNode, kind)),
                        () -> assertForeign(() -> context.leadingComments(foreignNode)),
                        () -> assertForeign(() -> context.trailingComments(foreignNode)),
                        () -> assertForeign(() -> context.danglingComments(foreignNode)),
                        () -> assertForeign(() -> context.verbatim(foreignNode)),
                        () -> assertForeign(() -> context.blankLinesBefore(foreignNode)),
                        () -> assertForeign(() -> context.separatorBefore(foreignNode)));
            }
            return delegate.format(node, context);
        };

        formatter(probing).format(CommentTestLanguage.parse("a = 1"));
    }

    @Test
    @DisplayName("current, ancestor and later nodes have not been formatted yet")
    void rejectsUnavailableDocuments() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1\nb = 2");
        final SyntaxNode first = tree.root().children().get(0);
        final SyntaxNode later = tree.root().children().get(1);
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.equals(first)) {
                assertAll(
                        () -> assertNotYet(() -> context.doc(node)),
                        () -> assertNotYet(() -> context.doc(tree.root())),
                        () -> assertNotYet(() -> context.doc(later)));
            }
            return delegate.format(node, context);
        };

        formatter(probing).format(tree);
    }

    @Test
    @DisplayName("descendants bypassed inside a verbatim region receive a distinct failure")
    void distinguishesDescendantsInsideVerbatimRegions() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = +");
        final SyntaxNode region = tree.root().firstChild();
        final SyntaxNode error = region.firstChild();
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.parent() == null) {
                assertAll(
                        () -> assertThat(context.docWithoutComments(region)).isNotNull(),
                        () -> assertThatThrownBy(() -> context.doc(error))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("lies inside a region kept verbatim"));
            }
            return delegate.format(node, context);
        };

        formatter(probing).format(tree);
    }

    @Test
    @DisplayName("captured contexts reject every operation after a successful call")
    void closesContextAfterSuccess() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1");
        final AtomicReference<FormatContext> captured = new AtomicReference<>();
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter capture = (node, context) -> {
            captured.set(context);
            return delegate.format(node, context);
        };
        formatter(capture).format(tree);
        final FormatContext context = captured.get();
        final SyntaxNode entry = tree.root().firstChild();
        final SyntaxToken token = tree.root().descendantTokens().iterator().next();
        final SyntaxKind kind = CommentTestLanguage.kind(CommentTestLanguage.Kind.IDENT);

        assertAll(
                () -> assertClosed(context::options),
                () -> assertClosed(context::comments),
                () -> assertClosed(() -> context.doc(entry)),
                () -> assertClosed(() -> context.docWithoutComments(entry)),
                () -> assertClosed(() -> context.token(token)),
                () -> assertClosed(() -> context.token(entry, kind)),
                () -> assertClosed(() -> context.leadingComments(entry)),
                () -> assertClosed(() -> context.trailingComments(entry)),
                () -> assertClosed(() -> context.danglingComments(entry)),
                () -> assertClosed(() -> context.verbatim(entry)),
                () -> assertClosed(() -> context.blankLinesBefore(entry)),
                () -> assertClosed(() -> context.separatorBefore(entry)));
    }

    @Test
    @DisplayName("a context closes when the node formatter throws")
    void closesContextAfterFailure() {
        final AtomicReference<FormatContext> captured = new AtomicReference<>();
        final IllegalArgumentException failure = new IllegalArgumentException("boom");
        final NodeFormatter throwing = (node, context) -> {
            captured.set(context);
            throw failure;
        };

        assertThatThrownBy(() -> formatter(throwing).format(CommentTestLanguage.parse("a = 1")))
                .isSameAs(failure);
        assertClosed(captured.get()::options);
    }

    @Test
    @DisplayName("token helpers preserve multiline text and leave missing tokens empty")
    void buildsTokenDocuments() {
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(CommentTestLanguage.node(
                CommentTestLanguage.Kind.LITERAL,
                List.of(CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "x\r\ny", List.of(), List.of())))));
        final AtomicReference<String> literal = new AtomicReference<>();
        final AtomicReference<String> missing = new AtomicReference<>();
        final NodeFormatter probing = (node, context) -> {
            if (node.kind().equals(CommentTestLanguage.kind(CommentTestLanguage.Kind.LITERAL))) {
                literal.set(DocPrinter.defaults().print(context.token(node.tokens().getFirst())));
                missing.set(DocPrinter.defaults().print(context.token(
                        node, CommentTestLanguage.kind(CommentTestLanguage.Kind.PLUS))));
            }
            return context.verbatim(node);
        };

        formatter(probing).format(tree);

        assertAll(
                () -> assertThat(literal).hasValue("x\ny"),
                () -> assertThat(missing).hasValue(""));
    }

    @Test
    @DisplayName("root verbatim output retains leading trivia outside its semantic range")
    void preservesLeadingTriviaForRootVerbatim() {
        final SyntaxTree tree = CommentTestLanguage.parse("# lead\n= x");
        final FormatResult result = formatter((node, context) -> context.verbatim(node)).format(tree);

        assertAll(
                () -> assertThat(result.text()).isEqualTo("# lead\n= x"),
                () -> assertThat(result.problems().stream().map(problem -> problem.code().id()).toList())
                        .doesNotContain("AN0901", "AN0902"));
    }

    @Test
    @DisplayName("blank-line scans handle text start, CRLF, comments and non-ASCII stopping characters")
    void countsBlankLinesBeforeNodes() {
        assertAll(
                () -> assertThat(blankLines("\n\na = 1", 0, 100)).isEqualTo(2),
                () -> assertThat(blankLines("a = 1\r\n\r\n\r\nb = 2", 1, 100)).isEqualTo(2),
                () -> assertThat(blankLines("a = 1\n \nb = 2", 2, 100)).isZero(),
                () -> assertThat(blankLines("\n\n# c\na = 1", 0, 100)).isEqualTo(2),
                () -> assertThat(blankLines("a = 1\n\n\nb = 2", 1, 1)).isEqualTo(1));
    }

    @Test
    @DisplayName("separatorBefore prints one mandatory line plus capped blank lines")
    void buildsSeparatorFromBlankLines() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1\n\n\nb = 2");
        final SyntaxNode second = tree.root().children().get(1);
        final AtomicReference<String> separator = new AtomicReference<>();
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.equals(second)) {
                separator.set(DocPrinter.defaults().print(context.separatorBefore(node)));
            }
            return delegate.format(node, context);
        };

        formatter(probing).format(tree);

        assertThat(separator).hasValue("\n\n");
    }

    /**
     * Builds a formatter with the shared language defaults.
     *
     * @param nodeFormatter callback under test
     * @return configured formatter
     */
    @NotNull
    private static Formatter formatter(@NotNull final NodeFormatter nodeFormatter) {
        return Formatter.create(
                nodeFormatter, FormatOptions.builder(CommentTestLanguage.comments()).build());
    }

    /**
     * Captures one child node's blank-line count under a requested cap.
     *
     * @param text source fixture
     * @param childIndex direct root child index
     * @param maximumBlankLines configured cap
     * @return captured count
     */
    private static int blankLines(@NotNull final String text, final int childIndex, final int maximumBlankLines) {
        final SyntaxTree tree = CommentTestLanguage.parse(text);
        final SyntaxNode target = tree.root().children().get(childIndex);
        final AtomicInteger result = new AtomicInteger(-1);
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.equals(target)) {
                result.set(context.blankLinesBefore(node));
            }
            return delegate.format(node, context);
        };
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .maxBlankLines(maximumBlankLines)
                .build();
        Formatter.create(probing, options).format(tree);
        return result.get();
    }

    /**
     * Asserts the foreign-tree failure shared by context element methods.
     *
     * @param operation operation expected to fail
     */
    private static void assertForeign(@NotNull final Runnable operation) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("belongs to another syntax tree");
    }

    /**
     * Asserts the not-yet-formatted failure shared by document accessors.
     *
     * @param operation operation expected to fail
     */
    private static void assertNotYet(@NotNull final Runnable operation) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("has not been formatted yet");
    }

    /**
     * Asserts the exact lifecycle failure of a captured context.
     *
     * @param operation operation expected to fail
     */
    private static void assertClosed(@NotNull final Runnable operation) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("format context used after its formatting call finished");
    }
}
