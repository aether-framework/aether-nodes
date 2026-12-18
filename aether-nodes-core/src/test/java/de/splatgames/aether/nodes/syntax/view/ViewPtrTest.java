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

package de.splatgames.aether.nodes.syntax.view;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxNodePtr;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed syntax pointers across equivalent, absent and deeply nested trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ViewPtrTest {

    /**
     * Depth used to prove iterative pointer resolution.
     */
    private static final int DEEP_DEPTH = 100_000;

    /**
     * Worker stack selected to expose recursive traversal.
     */
    private static final long STACK_SIZE = 256L * 1_024;

    @Test
    @DisplayName("a typed pointer resolves its view in another equivalent tree")
    void resolvesAcrossEquivalentTrees() {
        final SyntaxNode firstEntry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);
        final ViewPtr<ViewFixtures.Entry> pointer = ViewPtr.of(
                new ViewFixtures.Entry(firstEntry), ViewFixtures.Entry.TYPE);
        final SyntaxTree second = ViewFixtures.config();
        final ViewFixtures.Entry resolved = pointer.resolve(second);

        assertAll(
                () -> assertThat(pointer.ptr().range()).isEqualTo(TextRange.of(16, 21)),
                () -> assertThat(resolved).isNotNull(),
                () -> assertThat(resolved.tokenText(ViewFixtures.IDENT)).isEqualTo("debug"),
                () -> assertThat(pointer.resolve(ViewFixtures.empty())).isNull());
    }

    @Test
    @DisplayName("constructor and factory reject descriptors that do not accept the pointer kind")
    void rejectsNonAcceptingType() {
        final SyntaxNodePtr sectionPointer = new SyntaxNodePtr(ViewFixtures.SECTION, TextRange.of(0, 15));
        final SyntaxNode entryNode = ViewFixtures.config().root().child(ViewFixtures.ENTRY);
        final ViewFixtures.Entry entry = new ViewFixtures.Entry(entryNode);
        final ViewType<ViewFixtures.Entry> wrongType = ViewType.of(
                ViewFixtures.SECTION, ViewFixtures.Entry::new);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ViewPtr<>(sectionPointer, ViewFixtures.Entry.TYPE))
                        .withMessageContaining("ViewType{ENTRY}")
                        .withMessageContaining("test:SECTION"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewPtr.of(entry, wrongType))
                        .withMessageContaining("test:ENTRY"));
    }

    @Test
    @DisplayName("record equality combines pointer values with descriptor identity")
    void equalityUsesDescriptorIdentity() {
        final SyntaxNodePtr ptr = new SyntaxNodePtr(ViewFixtures.ENTRY, TextRange.of(16, 21));
        final ViewPtr<ViewFixtures.Entry> first = new ViewPtr<>(ptr, ViewFixtures.Entry.TYPE);
        final ViewPtr<ViewFixtures.Entry> same = new ViewPtr<>(
                new SyntaxNodePtr(ViewFixtures.ENTRY, TextRange.of(16, 21)), ViewFixtures.Entry.TYPE);
        final ViewType<ViewFixtures.Entry> otherType = ViewType.of(ViewFixtures.ENTRY, ViewFixtures.Entry::new);
        final ViewPtr<ViewFixtures.Entry> different = new ViewPtr<>(ptr, otherType);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(610),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(different.hashCode()).isEqualTo(610),
                () -> assertThat(first.toString()).isEqualTo(
                        "ViewPtr[ptr=SyntaxNodePtr[kind=ENTRY, range=TextRange[start=16, end=21]], "
                                + "type=ViewType{ENTRY}]")
                        .doesNotContain("\n", "\r"));
    }

    @Test
    @DisplayName("a union-typed pointer resolves through its selected leaf wrapper")
    void resolvesUnionLeaf() {
        final ViewFixtures.Section section = new ViewFixtures.Section(
                ViewFixtures.config().root().child(ViewFixtures.SECTION));
        final ViewPtr<ViewFixtures.Item> pointer = ViewPtr.of(section, ViewFixtures.Item.TYPE);

        assertThat(pointer.resolve(ViewFixtures.config())).isInstanceOf(ViewFixtures.Section.class);
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("a pointer resolves through 100000 nested nodes on a 256 KiB stack")
    void resolvesDeepTreeIteratively() throws InterruptedException {
        final SyntaxTree tree = ViewFixtures.deepChain(DEEP_DEPTH);
        final ViewPtr<ViewFixtures.Entry> pointer = new ViewPtr<>(
                new SyntaxNodePtr(ViewFixtures.ENTRY, TextRange.of(0, 1)), ViewFixtures.Entry.TYPE);
        final AtomicReference<ViewFixtures.Entry> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                result.set(pointer.resolve(tree));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "view-pointer-deep", STACK_SIZE);

        worker.start();
        worker.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(result.get().tokenText(ViewFixtures.IDENT)).isEqualTo("x"));
    }

    @Test
    @DisplayName("constructor factory and resolve reject null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final SyntaxNodePtr ptr = new SyntaxNodePtr(ViewFixtures.ENTRY, TextRange.empty(0));
        final ViewFixtures.Entry entry = new ViewFixtures.Entry(
                ViewFixtures.config().root().child(ViewFixtures.ENTRY));
        final ViewPtr<ViewFixtures.Entry> pointer = new ViewPtr<>(ptr, ViewFixtures.Entry.TYPE);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ViewPtr<ViewFixtures.Entry>(null, ViewFixtures.Entry.TYPE)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ViewPtr<ViewFixtures.Entry>(ptr, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewPtr.of(null, ViewFixtures.Entry.TYPE)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewPtr.of(entry, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> pointer.resolve(null)));
    }
}
