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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that positioned syntax operations remain iterative on extreme nesting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class SyntaxDeepTreeTest {

    /**
     * Deep nesting used to exceed practical call-stack depth by a wide margin.
     */
    private static final int DEEP_DEPTH = 100_000;

    /**
     * Lower dump depth whose indentation still produces about one hundred million characters.
     */
    private static final int DUMP_DEPTH = 10_000;

    /**
     * Explicit worker stack size used to expose accidental recursion.
     */
    private static final long STACK_SIZE = 256L * 1_024;

    @Test
    @DisplayName("100000 nested nodes complete all cursor operations on a 256 KiB stack")
    void cursorOperationsRemainIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final SyntaxTree tree = SyntaxFixtures.deepChain(DEEP_DEPTH);
                final SyntaxNode root = tree.root();
                final SyntaxToken token = root.firstToken();
                final SyntaxNode deepest = token.parent();
                final AtomicInteger eventCount = new AtomicInteger();
                final AtomicInteger walkCount = new AtomicInteger();
                root.preorder().forEach(_ -> eventCount.incrementAndGet());
                root.walk((_, _) -> {
                    walkCount.incrementAndGet();
                    return de.splatgames.aether.nodes.tree.WalkControl.CONTINUE;
                });
                final SyntaxTree replaced = token.replaceWith(token.green().withTokenText("y"));
                final SyntaxNodePtr pointer = SyntaxNodePtr.of(deepest);

                assertAll(
                        () -> assertThat(root.text()).isEqualTo("x"),
                        () -> assertThat(root.fullText()).isEqualTo("x"),
                        () -> assertThat(root.range()).isEqualTo(TextRange.of(0, 1)),
                        () -> assertThat(root.lastToken()).isEqualTo(token),
                        () -> assertThat(root.tokenAtOffset(1).left()).isEqualTo(token),
                        () -> assertThat(root.coveringElement(TextRange.empty(0))).isEqualTo(token),
                        () -> assertThat(eventCount).hasValue(DEEP_DEPTH * 2),
                        () -> assertThat(walkCount).hasValue(DEEP_DEPTH),
                        () -> assertThat(token).isEqualTo(root.firstToken()),
                        () -> assertThat(token.hashCode()).isEqualTo(root.firstToken().hashCode()),
                        () -> assertThat(token.toString()).isEqualTo("IDENT@0..1 \"x\""),
                        () -> assertThat(replaced.text()).isEqualTo("y"),
                        () -> assertThat(pointer.resolve(tree)).isNotNull());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "syntax-deep", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }

    @Test
    @DisplayName("10000 nested nodes dump iteratively at lower depth because indentation is quadratic")
    void dumpsRemainIterativeAtQuadraticOutputDepth() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final SyntaxNode root = SyntaxFixtures.deepChain(DUMP_DEPTH).root();
                final String indented = SyntaxDump.indented(root, TriviaDisplay.HIDDEN);
                final String sexpr = SyntaxDump.sexpr(root);

                assertAll(
                        () -> assertThat(indented).startsWith("LIST@0..1\n"),
                        () -> assertThat(indented).endsWith("IDENT@0..1 \"x\"\n"),
                        () -> assertThat(sexpr).startsWith("(LIST\n"),
                        () -> assertThat(sexpr).endsWith(")".repeat(DUMP_DEPTH)));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "syntax-deep-dumps", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }
}
