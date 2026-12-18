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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;

import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that sink and verifier tree walks do not consume the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class GreenTreeSinkDeepTreeTest {

    /**
     * Nesting depth far beyond a small Java thread stack.
     */
    private static final int DEPTH = 100_000;

    @Test
    @DisplayName("builds and verifies 100,000 nested nodes on a 256 KiB stack")
    void buildsDeepTreeWithoutStackOverflow() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<SyntaxTree> result = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final TokenBuffer tokens = SinkFixtures.tokens("x");
                final SyntaxTree tree = deepTree(tokens, DEPTH);
                final SyntaxTree reparsed = deepTree(tokens, DEPTH);
                assertAll(
                        () -> assertThat(tree.text()).isEqualTo("x"),
                        () -> assertThat(SyntaxVerifier.verify(tree, tokens)).isEmpty(),
                        () -> assertThat(SyntaxVerifier.verifyReparse(tree, _ -> reparsed)).isEmpty());
                result.set(tree);
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "green-tree-sink-deep", 256L * 1_024L);

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull());
    }

    @Test
    @DisplayName("renders a representative deep tree iteratively")
    void rendersRepresentativeDeepTree() {
        final SyntaxTree tree = deepTree(SinkFixtures.tokens("x"), 1_000);

        assertThat(SyntaxDump.indented(tree.root()))
                .startsWith("ROOT@0..1\n  ENTRY@0..1\n")
                .endsWith("IDENT@0..1 \"x\"\n  EOF@1..1 \"\"\n");
    }

    /**
     * Builds one identifier below repeated entry nodes and EOF directly inside the root.
     *
     * @param tokens the {@code x} token buffer
     * @param depth the number of entry wrappers
     * @return the completed attached tree
     */
    @NotNull
    private static SyntaxTree deepTree(@NotNull final TokenBuffer tokens, final int depth) {
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        for (int level = 0; level < depth; level++) {
            sink.startNode(kind(TestKind.ENTRY));
        }
        sink.token(kind(TestKind.IDENT), 0, 1);
        for (int level = 0; level < depth; level++) {
            sink.finishNode();
        }
        sink.token(kind(TestKind.EOF), 1, 1);
        sink.finishNode();
        return sink.finish();
    }
}
