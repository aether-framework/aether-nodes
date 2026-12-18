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

package de.splatgames.aether.nodes.syntax.edit;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that recording, rebuilding, mapping and text-edit generation remain iterative at extreme depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class SyntaxEditorDeepTreeTest {

    /**
     * Nesting depth far beyond a practical Java call stack.
     */
    private static final int DEPTH = 100_000;

    /**
     * Explicit worker stack size exposing accidental recursion.
     */
    private static final long STACK_SIZE = 256L * 1_024;

    @Test
    @DisplayName("replacement at depth 100000 finishes, maps, and emits edits on a 256 KiB stack")
    void replacementRemainsIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final SyntaxTree tree = EditFixtures.deepChain(DEPTH);
                final SyntaxToken token = tree.root().firstToken();
                final SyntaxNode parent = token.parent();
                final SyntaxEditor editor = SyntaxEditor.on(tree);
                editor.replace(token, GreenToken.of(EditFixtures.IDENT, "y"));
                final SyntaxEdit edit = editor.finish();

                assertAll(
                        () -> assertThat(edit.newTree().text()).isEqualTo("y"),
                        () -> assertThat(edit.map(parent)).isNotNull(),
                        () -> assertThat(EditFixtures.apply(tree.text(), edit.textEdits())).isEqualTo("y"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "syntax-editor-deep-replacement", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }

    @Test
    @DisplayName("deletion and insertion at depth 100000 finish on a 256 KiB stack")
    void deletionAndInsertionRemainIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final SyntaxTree tree = EditFixtures.deepChain(DEPTH);
                final SyntaxToken token = tree.root().firstToken();
                final SyntaxNode parent = token.parent();
                final SyntaxEditor editor = SyntaxEditor.on(tree);
                editor.delete(token);
                editor.insertChildren(parent, 0, List.of(GreenToken.of(EditFixtures.IDENT, "z")));
                final SyntaxEdit edit = editor.finish();

                assertAll(
                        () -> assertThat(edit.newTree().text()).isEqualTo("z"),
                        () -> assertThat(edit.map(parent)).isNotNull(),
                        () -> assertThat(EditFixtures.apply(tree.text(), edit.textEdits())).isEqualTo("z"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "syntax-editor-deep-delete-insert", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }
}
