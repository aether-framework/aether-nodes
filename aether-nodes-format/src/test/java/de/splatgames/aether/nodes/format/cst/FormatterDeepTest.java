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

import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the formatter driver remains iterative and linear on a deep left chain.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterDeepTest {

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand binary levels format on a 256 KiB stack within a bounded join")
    void formatsDeepLeftChainIteratively() throws InterruptedException {
        final GreenTrivia leadingWhitespace = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.WHITESPACE), " ".repeat(100_000));
        GreenElement expression = CommentTestLanguage.node(
                CommentTestLanguage.Kind.LITERAL,
                List.of(CommentTestLanguage.token(
                        CommentTestLanguage.Kind.NUMBER, "1", List.of(leadingWhitespace), List.of())));
        for (int depth = 0; depth < 100_000; depth++) {
            final GreenNode right = CommentTestLanguage.node(
                    CommentTestLanguage.Kind.LITERAL,
                    List.of(CommentTestLanguage.token(
                            CommentTestLanguage.Kind.NUMBER, "1", List.of(), List.of())));
            expression = CommentTestLanguage.node(
                    CommentTestLanguage.Kind.BINARY,
                    List.of(
                            expression,
                            CommentTestLanguage.token(
                                    CommentTestLanguage.Kind.PLUS, "+", List.of(), List.of()),
                            right));
        }
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(expression));
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter probing = (node, context) -> {
            if (node.kind().equals(CommentTestLanguage.kind(CommentTestLanguage.Kind.BINARY))) {
                context.blankLinesBefore(node);
            }
            return delegate.format(node, context);
        };
        final Formatter formatter = Formatter.create(
                probing, FormatOptions.builder(CommentTestLanguage.comments()).build());
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                formatter.format(tree);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "formatter-deep", 256L * 1024L);
        thread.setDaemon(true);

        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("deep formatter thread ended within five seconds").isFalse();
        assertThat(failure).hasValue(null);
    }
}
