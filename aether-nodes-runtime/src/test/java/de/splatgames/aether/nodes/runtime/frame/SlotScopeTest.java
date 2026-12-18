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

package de.splatgames.aether.nodes.runtime.frame;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexical slot allocation, resolution, limits and scope lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SlotScopeTest {

    @Test
    @DisplayName("duplicate declarations retain the first span and consume no slot")
    void reportsDuplicateWithoutConsumingSlot() {
        final Span firstSpan = Span.of(1, 2, 3);
        final SlotScope scope = SlotScope.function("f");
        final Declaration first = scope.declare("x", firstSpan, SlotKind.OBJECT);
        final Declaration duplicate = scope.declare("x", Span.of(1, 4, 5), SlotKind.PRIMITIVE);

        assertAll(
                () -> assertThat(first).isEqualTo(new Declaration.Declared(SlotKind.OBJECT, 0)),
                () -> assertThat(duplicate).isEqualTo(new Declaration.Duplicate("x", firstSpan)),
                () -> assertThat(scope.layout().objectSlots()).isEqualTo(1),
                () -> assertThat(scope.layout().primitiveSlots()).isZero());
        scope.close();
    }

    @Test
    @DisplayName("child blocks shadow names and sibling blocks never reuse slots")
    void shadowsWithoutReusingSlots() {
        final SlotScope root = SlotScope.function("f");
        root.declare("x", null, SlotKind.OBJECT);
        final SlotScope first = root.block();
        final Declaration shadow = first.declare("x", null, SlotKind.OBJECT);
        first.close();
        final SlotScope second = root.block();
        final Declaration sibling = second.declare("y", null, SlotKind.OBJECT);

        assertAll(
                () -> assertThat(shadow).isEqualTo(new Declaration.Declared(SlotKind.OBJECT, 1)),
                () -> assertThat(sibling).isEqualTo(new Declaration.Declared(SlotKind.OBJECT, 2)),
                () -> assertThat(second.resolve("x")).isEqualTo(new VariableRef.Local(SlotKind.OBJECT, 0)),
                () -> assertThat(second.resolve("y")).isEqualTo(new VariableRef.Local(SlotKind.OBJECT, 2)));
        second.close();
        root.close();
    }

    @Test
    @DisplayName("a closed sibling block is not visible to later siblings")
    void excludesClosedSiblingDeclarations() {
        final SlotScope root = SlotScope.function("f");
        final SlotScope first = root.block();
        first.declare("onlyFirst", null, SlotKind.OBJECT);
        first.close();
        final SlotScope second = root.block();

        assertThat(second.resolve("onlyFirst")).isEqualTo(new VariableRef.Unresolved("onlyFirst"));
        second.close();
        root.close();
    }

    @Test
    @DisplayName("capture depth counts function boundaries but not blocks")
    void resolvesAcrossFunctionBoundaries() {
        final SlotScope outer = SlotScope.function("outer");
        outer.declare("x", null, SlotKind.PRIMITIVE);
        final SlotScope middle = outer.nestedFunction("middle");
        middle.declare("middleValue", null, SlotKind.PRIMITIVE);
        final SlotScope inner = middle.nestedFunction("inner");
        final SlotScope block = inner.block();

        final VariableRef resolved = block.resolve("x");

        assertAll(
                () -> assertThat(resolved).isEqualTo(new VariableRef.Captured(2, SlotKind.PRIMITIVE, 0)),
                () -> assertThat(outer.layout().isCaptured(SlotKind.PRIMITIVE, 0)).isTrue(),
                () -> assertThat(middle.layout().isCaptured(SlotKind.PRIMITIVE, 0)).isFalse());
        block.close();
        inner.close();
        middle.close();
        outer.close();
    }

    @Test
    @DisplayName("block and function scopes return the correct layout identities")
    void exposesEnclosingFunctionLayout() {
        final SlotScope outer = SlotScope.function("outer");
        final SlotScope block = outer.block();

        assertThat(block.layout()).isSameAs(outer.layout());
        block.close();
        final SlotScope nested = outer.nestedFunction("nested");
        assertThat(nested.layout()).isNotSameAs(outer.layout());
        nested.close();
        outer.close();
    }

    @Test
    @DisplayName("function depth is available for nesting-limit diagnostics")
    void exposesFunctionDepth() {
        final SlotScope outer = SlotScope.function("outer");
        final SlotScope outerBlock = outer.block();

        assertThat(outerBlock.functionDepth()).isZero();
        outerBlock.close();
        final SlotScope nested = outer.nestedFunction("nested");
        final SlotScope nestedBlock = nested.block();

        assertAll(
                () -> assertThat(outer.functionDepth()).isZero(),
                () -> assertThat(nested.functionDepth()).isOne(),
                () -> assertThat(nestedBlock.functionDepth()).isOne(),
                () -> assertThat(nested.functionDepth()).isLessThan(SlotScope.MAX_FUNCTION_DEPTH));
        nestedBlock.close();
        nested.close();
        outer.close();
        assertThat(nested.functionDepth()).isOne();
    }

    @Test
    @DisplayName("a scope permits at most one open child and remains open after a rejected close")
    void enforcesChildStackDiscipline() {
        final SlotScope root = SlotScope.function("f");
        final SlotScope child = root.block();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> root.declare("x", null, SlotKind.OBJECT))
                        .withMessage("scope has an open child scope"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> root.resolve("x"))
                        .withMessage("scope has an open child scope"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(root::block)
                        .withMessage("scope has an open child scope"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> root.nestedFunction("nested"))
                        .withMessage("scope has an open child scope"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(root::close)
                        .withMessage("scope has an open child scope"),
                () -> assertThat(root.layout().isSealed()).isFalse());

        child.close();
        assertThat(root.declare("x", null, SlotKind.OBJECT))
                .isEqualTo(new Declaration.Declared(SlotKind.OBJECT, 0));
        root.close();
    }

    @Test
    @DisplayName("closing is idempotent and every mutating or resolving operation then fails")
    void closesIdempotently() {
        final SlotScope scope = SlotScope.function("f");
        scope.close();
        scope.close();

        assertAll(
                () -> assertThat(scope.layout().isSealed()).isTrue(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> scope.declare("x", null, SlotKind.OBJECT))
                        .withMessage("scope is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> scope.resolve("x"))
                        .withMessage("scope is closed"),
                () -> assertThatIllegalStateException().isThrownBy(scope::block).withMessage("scope is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> scope.nestedFunction("nested"))
                        .withMessage("scope is closed"));
    }

    @Test
    @DisplayName("public factories and operations reject every null required argument")
    void rejectsNullArguments() {
        final SlotScope scope = SlotScope.function("f");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SlotScope.function(null))
                        .withMessage("functionName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> scope.nestedFunction(null))
                        .withMessage("functionName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> scope.declare(null, null, SlotKind.OBJECT))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> scope.declare("x", null, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> scope.resolve(null))
                        .withMessage("name"));
        scope.close();
    }

    @Test
    @DisplayName("scope rendering is bounded and states its lifecycle")
    void rendersBoundedState() {
        final SlotScope scope = SlotScope.function("f");
        scope.declare("a", null, SlotKind.OBJECT);
        scope.declare("b", null, SlotKind.PRIMITIVE);

        assertThat(scope.toString()).isEqualTo("SlotScope[function f, names=2, open]");
        scope.close();
        assertThat(scope.toString()).isEqualTo("SlotScope[function f, names=2, closed]");
    }

    @Test
    @Timeout(60)
    @DisplayName("each slot kind accepts 65536 declarations and rejects the next")
    void enforcesPerKindSlotLimit() {
        final SlotScope scope = SlotScope.function("many");
        for (int slot = 0; slot < SlotScope.MAX_SLOTS; slot++) {
            final Declaration declaration = scope.declare("o" + slot, null, SlotKind.OBJECT);
            assertThat(declaration).isEqualTo(new Declaration.Declared(SlotKind.OBJECT, slot));
        }

        assertAll(
                () -> assertThat(scope.layout().objectSlots()).isEqualTo(65_536),
                () -> assertThat(scope.declare("primitive", null, SlotKind.PRIMITIVE))
                        .isEqualTo(new Declaration.Declared(SlotKind.PRIMITIVE, 0)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> scope.declare("overflow", null, SlotKind.OBJECT))
                        .withMessage("function many exceeds 65536 OBJECT slots"));
        scope.close();
    }

    @Test
    @Timeout(60)
    @DisplayName("function nesting accepts depth 65535 and rejects depth 65536")
    void enforcesFunctionDepthLimit() {
        final SlotScope[] scopes = new SlotScope[SlotScope.MAX_FUNCTION_DEPTH + 1];
        scopes[0] = SlotScope.function("root");
        scopes[0].declare("captured", null, SlotKind.PRIMITIVE);
        for (int depth = 1; depth <= SlotScope.MAX_FUNCTION_DEPTH; depth++) {
            scopes[depth] = scopes[depth - 1].nestedFunction("nested");
        }

        assertAll(
                () -> assertThat(scopes[SlotScope.MAX_FUNCTION_DEPTH].resolve("captured"))
                        .isEqualTo(new VariableRef.Captured(
                                SlotScope.MAX_FUNCTION_DEPTH, SlotKind.PRIMITIVE, 0)),
                () -> assertThat(scopes[0].layout().isCaptured(SlotKind.PRIMITIVE, 0)).isTrue());
        assertThatIllegalStateException()
                .isThrownBy(() -> scopes[SlotScope.MAX_FUNCTION_DEPTH].nestedFunction("overflow"))
                .withMessage("function nesting exceeds 65535 levels below the outermost function");

        for (int depth = SlotScope.MAX_FUNCTION_DEPTH; depth >= 0; depth--) {
            scopes[depth].close();
        }
        assertThat(scopes[0].layout().isSealed()).isTrue();
    }

    @Test
    @Timeout(60)
    @DisplayName("resolution walks one hundred thousand block scopes without recursion")
    void resolvesDeepBlockChainIteratively() {
        final int depth = 100_000;
        final SlotScope[] scopes = new SlotScope[depth + 1];
        scopes[0] = SlotScope.function("deep");
        scopes[0].declare("root", null, SlotKind.OBJECT);
        for (int index = 1; index <= depth; index++) {
            scopes[index] = scopes[index - 1].block();
        }

        assertThat(scopes[depth].resolve("root")).isEqualTo(new VariableRef.Local(SlotKind.OBJECT, 0));

        for (int index = depth; index >= 0; index--) {
            scopes[index].close();
        }
    }
}
