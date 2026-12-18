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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cooperative cancellation and retry semantics during finishing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditorCancellationTest {

    /**
     * Number of wide children used to cross several cancellation intervals.
     */
    private static final int ELEMENT_COUNT = 4_096;

    /**
     * Number of replacement leaves that reaches the first text-edit cancellation check exactly.
     */
    private static final int TEXT_EDIT_CHILD_COUNT = 1_017;

    @Test
    @DisplayName("cancellation aborts a wide rebuild and leaves the editor available for retry")
    void cancellationLeavesEditorUsable() {
        final SyntaxTree tree = EditFixtures.wide(ELEMENT_COUNT);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 0, List.of());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> editor.finish(cancellation))
                .isInstanceOf(CancelledException.class);
        assertAll(
                () -> assertThat(editor.isEmpty()).isFalse(),
                () -> assertThat(editor).hasToString("SyntaxEditor[operations=1]"),
                () -> assertThat(editor.finish(Cancellation.NONE).newTree().text())
                        .isEqualTo("x".repeat(ELEMENT_COUNT)));
    }

    @Test
    @DisplayName("cancellation observes a large replacement while constructing its text edit")
    void cancellationCoversTextEditConstruction() {
        final List<GreenElement> replacementChildren = new ArrayList<>(TEXT_EDIT_CHILD_COUNT);
        for (int index = 0; index < TEXT_EDIT_CHILD_COUNT; index++) {
            replacementChildren.add(GreenToken.of(EditFixtures.IDENT, "x"));
        }
        final SyntaxTree tree = SyntaxTree.of(
                GreenNode.of(EditFixtures.FILE, List.of(GreenToken.of(EditFixtures.IDENT, "a"))), SourceId.of(0));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(tree.root().element(0), GreenNode.of(EditFixtures.LIST, replacementChildren));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return true;
        };

        assertThatThrownBy(() -> editor.finish(cancellation)).isInstanceOf(CancelledException.class);

        assertAll(
                () -> assertThat(polls.get()).isEqualTo(1),
                () -> assertThat(editor.finish(Cancellation.NONE).newTree().text())
                        .isEqualTo("x".repeat(TEXT_EDIT_CHILD_COUNT)));
    }

    @Test
    @DisplayName("the no-argument and explicit-none overloads produce identical trees and edits")
    void noCancellationOverloadsAreEquivalent() {
        final SyntaxTree firstTree = EditFixtures.attached();
        final SyntaxEditor firstEditor = SyntaxEditor.on(firstTree);
        firstEditor.delete(firstTree.root().element(0));
        final SyntaxEdit first = firstEditor.finish();

        final SyntaxTree secondTree = EditFixtures.attached();
        final SyntaxEditor secondEditor = SyntaxEditor.on(secondTree);
        secondEditor.delete(secondTree.root().element(0));
        final SyntaxEdit second = secondEditor.finish(Cancellation.NONE);

        assertAll(
                () -> assertThat(second.newTree().text()).isEqualTo(first.newTree().text()),
                () -> assertThat(second.textEdits()).isEqualTo(first.textEdits()));
    }

    @Test
    @DisplayName("the source-unit and source-unit-with-none overloads are equivalent")
    void sourceUnitOverloadsAreEquivalent() {
        final SyntaxTree firstTree = EditFixtures.attached();
        final SyntaxEditor firstEditor = SyntaxEditor.on(firstTree);
        firstEditor.delete(firstTree.root().element(0));
        final SyntaxEdit first = firstEditor.finish(SourceId.of(7));

        final SyntaxTree secondTree = EditFixtures.attached();
        final SyntaxEditor secondEditor = SyntaxEditor.on(secondTree);
        secondEditor.delete(secondTree.root().element(0));
        final SyntaxEdit second = secondEditor.finish(SourceId.of(7), Cancellation.NONE);

        assertAll(
                () -> assertThat(second.newTree().unit()).isEqualTo(first.newTree().unit()),
                () -> assertThat(second.newTree().text()).isEqualTo(first.newTree().text()),
                () -> assertThat(second.textEdits()).isEqualTo(first.textEdits()));
    }

    @Test
    @DisplayName("a never-cancelled token is polled at bounded intervals rather than for every child")
    void pollsAtBoundedIntervals() {
        final SyntaxTree tree = EditFixtures.wide(ELEMENT_COUNT);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 0, List.of());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };

        assertThat(editor.finish(cancellation)).isNotNull();

        assertThat(polls.get())
                .isGreaterThanOrEqualTo(ELEMENT_COUNT / 1_024)
                .isLessThanOrEqualTo(ELEMENT_COUNT);
    }
}
