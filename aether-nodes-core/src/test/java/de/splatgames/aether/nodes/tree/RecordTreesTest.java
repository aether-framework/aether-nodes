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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.tree.foreign.ForeignNodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies record-tree construction, child projection, rebuilding and shallow copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesTest {

    @Test
    @DisplayName("factories reject null, primitive and array node types")
    void rejectsInvalidConstruction() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RecordTrees.of(null, MethodHandles.lookup()))
                        .withMessage("nodeType"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RecordTrees.of(Object.class, null))
                        .withMessage("lookup"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RecordTrees.of(int.class, MethodHandles.lookup()))
                        .withMessage("nodeType int must be a class or interface"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RecordTrees.of(Object[].class, MethodHandles.lookup()))
                        .withMessage("nodeType [Ljava.lang.Object; must be a class or interface"));
    }

    @Test
    @DisplayName("children project direct, list, optional and array nodes in declaration order")
    void projectsContainerChildren() {
        final RecordFixtures.Num first = new RecordFixtures.Num(1);
        final RecordFixtures.Num second = new RecordFixtures.Num(2);
        final RecordFixtures.Call call = new RecordFixtures.Call(
                "f",
                List.of(first, second),
                Optional.of(RecordFixtures.Nil.INSTANCE),
                new RecordFixtures.Expr[]{new RecordFixtures.Num(9)},
                RecordFixtures.Op.PLUS);

        assertThat(RecordTreesTest.<RecordFixtures.Expr>materialize(RecordFixtures.TREES.children(call)))
                .containsExactly(first, second, RecordFixtures.Nil.INSTANCE, new RecordFixtures.Num(9));
        assertThat(RecordTreesTest.<RecordFixtures.Expr>materialize(
                RecordFixtures.TREES.children(new RecordFixtures.Add(first, second))))
                .containsExactly(first, second);
        assertThat(RecordFixtures.TREES.children(new RecordFixtures.Neg(null))).isEmpty();
        assertThat(RecordFixtures.TREES.children(new RecordFixtures.Nothing())).isEmpty();
        assertThat(RecordFixtures.TREES.children(RecordFixtures.Nil.INSTANCE)).isEmpty();
    }

    @Test
    @DisplayName("children skip null and non-node container elements but retain their list positions for rebuilding")
    void skipsNonNodeContainerElements() {
        final RecordFixtures.Num child = new RecordFixtures.Num(1);
        final List<RecordFixtures.Expr> mixed = RecordFixtures.mixedArgs(null, Integer.valueOf(7), child);
        final RecordFixtures.Call call = new RecordFixtures.Call(
                "f", mixed, Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);

        assertThat(RecordTreesTest.<RecordFixtures.Expr>materialize(
                RecordFixtures.TREES.children(call))).containsExactly(child);

        final RecordFixtures.Num replacement = new RecordFixtures.Num(2);
        final RecordFixtures.Call rebuilt = (RecordFixtures.Call) RecordFixtures.TREES
                .withChildren(call, List.of(replacement));
        assertThat(rebuilt.args().toArray()).containsExactly(null, Integer.valueOf(7), replacement);
        assertThatThrownBy(() -> rebuilt.args().add(child)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("children expose a fresh unmodifiable list and recognize Object-declared runtime nodes")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void returnsUnmodifiableChildList() {
        final RecordFixtures.Num child = new RecordFixtures.Num(1);
        final List<? extends RecordFixtures.Expr> children = RecordFixtures.TREES
                .children(new RecordFixtures.Wrap(child));

        assertThat(RecordTreesTest.<RecordFixtures.Expr>materialize(children)).containsExactly(child);
        assertThatThrownBy(() -> ((List) children).add(new RecordFixtures.Num(2)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(RecordFixtures.TREES.children(new RecordFixtures.Wrap("x"))).isEmpty();
    }

    @Test
    @DisplayName("withChildren preserves identity when all replacements are identical and rebuilds one changed child")
    void rebuildsOnlyWhenAChildChanges() {
        final RecordFixtures.Num left = new RecordFixtures.Num(1);
        final RecordFixtures.Num right = new RecordFixtures.Num(2);
        final RecordFixtures.Add add = new RecordFixtures.Add(left, right);
        final RecordFixtures.Num replacement = new RecordFixtures.Num(3);

        assertThat(RecordFixtures.TREES.withChildren(add, List.of(left, right))).isSameAs(add);
        final RecordFixtures.Add rebuilt = (RecordFixtures.Add) RecordFixtures.TREES
                .withChildren(add, List.of(replacement, right));
        assertThat(rebuilt.left()).isSameAs(replacement);
        assertThat(rebuilt.right()).isSameAs(right);
    }

    @Test
    @DisplayName("withChildren rejects size, null and declared-type incompatibilities explicitly")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void validatesReplacementChildren() {
        final RecordFixtures.Add add = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Num(2));
        final List wrongType = List.of("not an expression");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(add, List.of(add.left())))
                .withMessageContaining("has 2 children but received 1 replacements");
        assertThatNullPointerException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(
                        add, Arrays.asList(add.left(), null)))
                .withMessageContaining("children contains null at index 1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(
                        new RecordFixtures.Wrap(new RecordFixtures.Num(1)), wrongType))
                .withMessageContaining("component payload")
                .withMessageContaining("expected node type");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(RecordFixtures.Nil.INSTANCE, List.of(add)))
                .withMessageContaining("has 0 children but received 1 replacements");
    }

    @Test
    @DisplayName("a changed concrete ArrayList component is rejected before constructor invocation")
    void rejectsConcreteListRebuildType() {
        final ArrayList<RecordFixtures.Expr> children = new ArrayList<>();
        children.add(new RecordFixtures.Num(1));
        final RecordFixtures.ListBox box = new RecordFixtures.ListBox(children);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(
                        box, List.of(new RecordFixtures.Num(2))))
                .withMessageContaining("component children")
                .withMessageContaining(ArrayList.class.getName())
                .withMessageContaining("immutable rebuilt list type");
    }

    @Test
    @DisplayName("array rebuilding uses the declared component type rather than a covariant runtime type")
    void rebuildsCovariantArrayWithDeclaredType() {
        final RecordFixtures.Expr[] covariant = new RecordFixtures.Num[]{new RecordFixtures.Num(1)};
        final RecordFixtures.ArrayBox box = new RecordFixtures.ArrayBox(covariant);

        final RecordFixtures.ArrayBox rebuilt = (RecordFixtures.ArrayBox) RecordFixtures.TREES
                .withChildren(box, List.of(RecordFixtures.Nil.INSTANCE));

        assertThat((Object[]) rebuilt.children()).containsExactly(RecordFixtures.Nil.INSTANCE);
        assertThat(rebuilt.children().getClass().getComponentType()).isEqualTo(RecordFixtures.Expr.class);
    }

    @Test
    @DisplayName("type-variable arrays rebuild with their declared bound component type")
    void rebuildsTypeVariableArrayWithDeclaredComponentType() {
        final RecordFixtures.GenericArrayBox<RecordFixtures.Expr> box = new RecordFixtures.GenericArrayBox<>(
                new RecordFixtures.Num[]{new RecordFixtures.Num(1)});

        final RecordFixtures.GenericArrayBox<?> rebuilt = (RecordFixtures.GenericArrayBox<?>) RecordFixtures.TREES
                .withChildren(box, List.of(RecordFixtures.Nil.INSTANCE));

        assertThat((Object[]) rebuilt.children()).containsExactly(RecordFixtures.Nil.INSTANCE);
        assertThat(rebuilt.children().getClass().getComponentType()).isEqualTo(RecordFixtures.Expr.class);
    }

    @Test
    @DisplayName("type-variable arrays reject replacements outside their declared bound")
    void rejectsIncompatibleTypeVariableArrayReplacement() {
        final RecordFixtures.GenericNumArrayBox<RecordFixtures.Num> box = new RecordFixtures.GenericNumArrayBox<>(
                new RecordFixtures.Num[]{new RecordFixtures.Num(1)});

        assertThatIllegalArgumentException()
                .isThrownBy(() -> RecordFixtures.TREES.withChildren(box, List.of(RecordFixtures.Nil.INSTANCE)))
                .withMessageContaining("component children")
                .withMessageContaining(RecordFixtures.Num.class.getName());
    }

    @Test
    @DisplayName("canonical-constructor and overridden-accessor runtime exceptions propagate unchanged")
    void propagatesUserCodeExceptions() {
        final RecordFixtures.Guarded guarded = new RecordFixtures.Guarded(new RecordFixtures.Num(1));
        final RecordFixtures.ThrowingAccessor throwing = new RecordFixtures.ThrowingAccessor(
                new RecordFixtures.Num(1));

        assertThatThrownBy(() -> RecordFixtures.TREES.withChildren(
                guarded, List.of(RecordFixtures.Nil.INSTANCE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("nil is forbidden");
        assertThat(RecordFixtures.TREES.children(
                new RecordFixtures.OverrideNode(new RecordFixtures.Num(1)))).isEmpty();
        assertThatThrownBy(() -> RecordFixtures.TREES.children(throwing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("accessor failed");
    }

    @Test
    @DisplayName("copy is shallow, creates record identities and preserves atomic node identities")
    void copiesOneNodeShallowly() {
        final RecordFixtures.Num left = new RecordFixtures.Num(1);
        final RecordFixtures.Add add = new RecordFixtures.Add(left, new RecordFixtures.Num(2));
        final RecordFixtures.Add copy = (RecordFixtures.Add) RecordFixtures.TREES.copy(add);
        final RecordFixtures.Nothing nothing = new RecordFixtures.Nothing();

        assertAll(
                () -> assertThat(copy).isNotSameAs(add),
                () -> assertThat(copy.left()).isSameAs(left),
                () -> assertThat(RecordFixtures.TREES.equal(add, copy)).isTrue(),
                () -> assertThat(RecordFixtures.TREES.copy(nothing)).isNotSameAs(nothing),
                () -> assertThat(RecordFixtures.TREES.copy(RecordFixtures.Nil.INSTANCE))
                        .isSameAs(RecordFixtures.Nil.INSTANCE));
    }

    @Test
    @DisplayName("layout access fails lazily for a foreign package-private record and succeeds with its lookup")
    void requiresAReachableLookup() {
        final ForeignNodes.Marker hidden = ForeignNodes.hidden();
        final RecordTrees<ForeignNodes.Marker> inaccessible = RecordTrees.of(
                ForeignNodes.Marker.class, MethodHandles.lookup());
        final RecordTrees<ForeignNodes.Marker> accessible = RecordTrees
                .builder(ForeignNodes.Marker.class)
                .lookup(MethodHandles.lookup())
                .lookup(ForeignNodes.lookup())
                .build();

        assertThatThrownBy(() -> inaccessible.children(hidden))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("record class de.splatgames.aether.nodes.tree.foreign.ForeignNodes$Hidden")
                .hasMessageContaining("is not accessible from any supplied lookup");
        assertThat(accessible.children(hidden)).isEmpty();
        assertThat(accessible.copy(hidden)).isNotSameAs(hidden);
    }

    @Test
    @DisplayName("cached traversal and rewriter facades retain the record shape by identity")
    void returnsCachedFacades() {
        assertAll(
                () -> assertThat(RecordFixtures.TREES.traversal())
                        .isSameAs(RecordFixtures.TREES.traversal()),
                () -> assertThat(RecordFixtures.TREES.rewriter())
                        .isSameAs(RecordFixtures.TREES.rewriter()),
                () -> assertThat(RecordFixtures.TREES.traversal().shape()).isSameAs(RecordFixtures.TREES),
                () -> assertThat(RecordFixtures.TREES.rewriter().shape()).isSameAs(RecordFixtures.TREES),
                () -> assertThat(RecordFixtures.TREES.nodeType()).isEqualTo(RecordFixtures.Expr.class));
    }

    @Test
    @DisplayName("builder requires a lookup, snapshots configuration and can build independent adapters repeatedly")
    void buildsFromSnapshots() {
        final RecordTrees.Builder<RecordFixtures.Expr> builder = RecordTrees
                .builder(RecordFixtures.Expr.class);
        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("at least one lookup is required; call lookup(MethodHandles.lookup())");

        assertThat(builder.lookup(RecordFixtures.lookup())).isSameAs(builder);
        final RecordTrees<RecordFixtures.Expr> first = builder.build();
        final RecordTrees<RecordFixtures.Expr> second = builder.build();
        assertThat(builder.leafType(RecordFixtures.Expr.class)).isSameAs(builder);
        final RecordTrees<RecordFixtures.Expr> leafConfigured = builder.build();
        final RecordFixtures.Add add = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Num(2));

        assertThat(first).isNotSameAs(second);
        assertThat(first.children(add)).hasSize(2);
        assertThat(leafConfigured.children(add)).isEmpty();
        assertThat(builder.toString())
                .contains("nodeType=" + RecordFixtures.Expr.class.getName())
                .contains("lookups=1")
                .contains(RecordFixtures.Expr.class.getName());
    }

    @Test
    @DisplayName("toString is bounded and names configuration without computing a layout")
    void describesConfiguration() {
        assertThat(RecordFixtures.TREES)
                .hasToString("RecordTrees[nodeType=" + RecordFixtures.Expr.class.getName()
                        + ", lookups=1, leafTypes=[]]");
    }
    /**
     * Materializes a covariant child list with its common element type for literal assertions.
     *
     * @param <N> the node type
     * @param values the covariant child values
     * @return an immutable typed copy
     */
    @NotNull
    private static <N> List<N> materialize(@NotNull final List<? extends N> values) {
        return List.copyOf(values);
    }

}
