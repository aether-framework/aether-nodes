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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies method-handle access and generic component classification in {@link RecordLayout}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings({"ArrayRecordComponent", "UnusedMethod"})
class RecordLayoutTest {

    @Test
    @DisplayName("classifies raw, wildcard, bounded and nested generic component shapes")
    void classifiesGenericShapes() {
        final RecordLayout layout = RecordLayout.of(
                Shapes.class, Expr.class, List.of(), List.of(MethodHandles.lookup()));

        assertThat(layout.slots())
                .extracting(RecordLayout.Slot::name)
                .containsExactly("raw", "wild", "upper", "nested", "variable", "rawOptional", "optional",
                        "primitives", "nodes", "object", "mapping");
        assertThat(layout.slots())
                .extracting(RecordLayout.Slot::kind)
                .containsExactly(
                        RecordLayout.SlotKind.LIST,
                        RecordLayout.SlotKind.LIST,
                        RecordLayout.SlotKind.LIST,
                        RecordLayout.SlotKind.LEAF,
                        RecordLayout.SlotKind.LIST,
                        RecordLayout.SlotKind.OPTIONAL,
                        RecordLayout.SlotKind.OPTIONAL,
                        RecordLayout.SlotKind.LEAF,
                        RecordLayout.SlotKind.ARRAY,
                        RecordLayout.SlotKind.NODE,
                        RecordLayout.SlotKind.LEAF);
        assertThat(layout.slots().get(0).elementType()).isEqualTo(Object.class);
        assertThat(layout.slots().get(1).elementType()).isEqualTo(Object.class);
        assertThat(layout.slots().get(2).elementType()).isEqualTo(Expr.class);
        assertThat(layout.slots().get(4).elementType()).isEqualTo(Expr.class);
        assertThat(layout.slots().get(8).elementType()).isEqualTo(Expr.class);
    }

    @Test
    @DisplayName("configured leaf types win over node-compatible record types")
    void leafTypesTakePrecedence() {
        final RecordLayout regular = RecordLayout.of(
                Pair.class, Record.class, List.of(), List.of(MethodHandles.lookup()));
        final RecordLayout configured = RecordLayout.of(
                Pair.class, Record.class, List.of(Span.class), List.of(MethodHandles.lookup()));

        assertThat(regular.slots())
                .extracting(RecordLayout.Slot::kind)
                .containsExactly(RecordLayout.SlotKind.LEAF, RecordLayout.SlotKind.NODE);
        assertThat(configured.slots())
                .extracting(RecordLayout.Slot::kind)
                .containsExactly(RecordLayout.SlotKind.LEAF, RecordLayout.SlotKind.LEAF);
    }

    @Test
    @DisplayName("uses a later lookup when an earlier lookup cannot access the record")
    void searchesLookupsInOrder() {
        final RecordLayout layout = RecordLayout.of(
                NumberNode.class,
                Expr.class,
                List.of(),
                List.of(MethodHandles.publicLookup(), MethodHandles.lookup()));
        final NumberNode node = new NumberNode(7);

        assertThat(layout.atomic()).isFalse();
        assertThat(layout.type()).isEqualTo(NumberNode.class);
        assertThat(layout.value(layout.slots().getFirst(), node)).isEqualTo(7L);
        assertThat(layout.construct(new Object[]{8L})).isEqualTo(new NumberNode(8));
        assertThatThrownBy(() -> layout.slots().add(layout.slots().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("reports an inaccessible package-private record with the package lookup remedy")
    void rejectsInaccessibleRecord() {
        assertThatThrownBy(() -> RecordLayout.of(
                NumberNode.class, Expr.class, List.of(), List.of(MethodHandles.publicLookup())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("record class " + NumberNode.class.getName() + " in package "
                        + NumberNode.class.getPackageName()
                        + " is not accessible from any supplied lookup; pass MethodHandles.lookup() from package "
                        + NumberNode.class.getPackageName()
                        + " to RecordTrees.builder(...).lookup(...)");
    }

    @Test
    @DisplayName("treats non-record classes as atomic without requiring a lookup")
    void createsAtomicLayout() {
        final RecordLayout layout = RecordLayout.of(Atom.class, Expr.class, List.of(), List.of());

        assertThat(layout.atomic()).isTrue();
        assertThat(layout.slots()).isEmpty();
        assertThatThrownBy(() -> layout.construct(new Object[0]))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("has no record constructor");
    }

    @Test
    @DisplayName("propagates overridden accessor and compact-constructor runtime exceptions")
    void propagatesUserExceptions() {
        final RecordLayout explosiveLayout = RecordLayout.of(
                Explosive.class, Expr.class, List.of(), List.of(MethodHandles.lookup()));
        final RecordLayout guardedLayout = RecordLayout.of(
                Guarded.class, Expr.class, List.of(), List.of(MethodHandles.lookup()));

        assertThatThrownBy(() -> explosiveLayout.value(
                explosiveLayout.slots().getFirst(), new Explosive(new NumberNode(1))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("accessor failed");
        assertThatThrownBy(() -> guardedLayout.construct(new Object[]{new NumberNode(-1)}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("negative child");
    }

    /**
     * Common node marker for layout fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Expr {
    }

    /**
     * Primitive-leaf node used for accessor and constructor tests.
     *
     * @param value the primitive value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberNode(long value) implements Expr {
    }

    /**
     * Non-record atomic node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Atom implements Expr {
    }

    /**
     * Unrelated record considered a node only under the broad {@link Record} node type.
     *
     * @param value the shallow value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Span(int value) {
    }

    /**
     * Pairs an interface component and an unrelated record component.
     *
     * @param expression the interface component
     * @param span the unrelated record component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull Expr expression, @NotNull Span span) {
    }

    /**
     * Carries every generic shape required by the classification matrix.
     *
     * @param <T> the type-variable node subtype
     * @param raw the raw list
     * @param wild the wildcard list
     * @param upper the upper-bounded list
     * @param nested the nested list leaf
     * @param variable the type-variable list
     * @param rawOptional the raw optional
     * @param optional the typed optional
     * @param primitives the primitive-array leaf
     * @param nodes the node array
     * @param object the object-declared node slot
     * @param mapping the unrelated map leaf
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("rawtypes")
    private record Shapes<T extends Expr>(@NotNull List raw,
            @NotNull List<?> wild,
            @NotNull List<? extends Expr> upper,
            @NotNull List<List<Expr>> nested,
            @NotNull List<T> variable,
            @NotNull Optional rawOptional,
            @NotNull Optional<Expr> optional,
            @NotNull int[] primitives,
            @NotNull Expr[] nodes,
            @NotNull Object object,
            @NotNull Map<String, Expr> mapping) {
    }

    /**
     * Overrides an accessor with a runtime failure.
     *
     * @param child the stored child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Explosive(@NotNull Expr child) implements Expr {

        /**
         * Throws the fixture failure.
         *
         * @return never returns normally
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public Expr child() {
            throw new IllegalStateException("accessor failed");
        }
    }

    /**
     * Rejects a negative numeric child in its canonical constructor.
     *
     * @param child the child to validate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Guarded(@NotNull Expr child) implements Expr {

        /**
         * Rejects a negative numeric child.
         *
         * @throws IllegalArgumentException if {@code child} is a negative number node
         */
        @SuppressWarnings("RequireJavadocComplete")
        Guarded {
            if (child instanceof NumberNode number && number.value() < 0) {
                throw new IllegalArgumentException("negative child");
            }
        }
    }
}
