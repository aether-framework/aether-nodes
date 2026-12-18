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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies literal record-tree dump grammar, escaping and deterministic ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesDumpTest {

    @Test
    @DisplayName("dumps direct child records with declaration-ordered indentation")
    void dumpsDirectChildren() {
        final RecordFixtures.Expr root = new RecordFixtures.Add(
                new RecordFixtures.Num(1),
                new RecordFixtures.Mul(
                        new RecordFixtures.Num(2),
                        new RecordFixtures.Neg(new RecordFixtures.Num(3))));

        assertThat(RecordFixtures.TREES.dump(root)).isEqualTo("""
                Add
                  left: Num(value=1)
                  right: Mul
                    left: Num(value=2)
                    right: Neg
                      operand: Num(value=3)
                """);
    }

    @Test
    @DisplayName("dumps list, optional and array containers beside shallow record leaves")
    void dumpsContainers() {
        final RecordFixtures.Call call = new RecordFixtures.Call(
                "f",
                List.of(new RecordFixtures.Num(1), new RecordFixtures.Num(2)),
                Optional.of(RecordFixtures.Nil.INSTANCE),
                new RecordFixtures.Expr[]{new RecordFixtures.Num(9)},
                RecordFixtures.Op.PLUS);

        assertThat(RecordFixtures.TREES.dump(call)).isEqualTo("""
                Call(name="f", op=PLUS)
                  args: [2]
                    [0]: Num(value=1)
                    [1]: Num(value=2)
                  receiver: Nil.INSTANCE
                  extras: [1]
                    [0]: Num(value=9)
                """);
    }

    @Test
    @DisplayName("dumps empty, null and atomic shapes with one final newline")
    void dumpsEmptyAndAtomicShapes() {
        final RecordFixtures.Call empty = new RecordFixtures.Call(
                "g", List.of(), Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.MINUS);

        assertThat(RecordFixtures.TREES.dump(empty)).isEqualTo("""
                Call(name="g", op=MINUS)
                  args: []
                  receiver: empty
                  extras: []
                """);
        assertThat(RecordFixtures.TREES.dump(new RecordFixtures.Neg(null)))
                .isEqualTo("Neg\n  operand: null\n");
        assertThat(RecordFixtures.TREES.dump(new RecordFixtures.Nothing())).isEqualTo("Nothing\n");
        assertThat(RecordFixtures.TREES.dump(RecordFixtures.Nil.INSTANCE)).isEqualTo("Nil.INSTANCE\n");
    }

    @Test
    @DisplayName("dumps an atomic enum constant-specific class body with its declaring enum name")
    void dumpsAtomicEnumConstantSpecificClassBody() {
        assertThat(RecordFixtures.TREES.dump(RecordFixtures.BodyNil.INSTANCE)).isEqualTo("BodyNil.INSTANCE\n");
        assertThat(RecordFixtures.TREES.dump(new RecordFixtures.Neg(RecordFixtures.BodyNil.INSTANCE)))
                .isEqualTo("Neg\n  operand: BodyNil.INSTANCE\n");
    }

    @Test
    @DisplayName("dumps null and non-node values at their original child-container indices")
    void dumpsMixedContainerValues() {
        final RecordFixtures.Call call = new RecordFixtures.Call(
                "m",
                RecordFixtures.mixedArgs(null, Integer.valueOf(7), new RecordFixtures.Num(1)),
                null,
                new RecordFixtures.Expr[0],
                RecordFixtures.Op.PLUS);

        assertThat(RecordFixtures.TREES.dump(call)).isEqualTo("""
                Call(name="m", op=PLUS)
                  args: [3]
                    [0]= null
                    [1]= 7
                    [2]: Num(value=1)
                  receiver: null
                  extras: []
                """);
        assertThat(RecordFixtures.TREES.dump(new RecordFixtures.Wrap("x")))
                .isEqualTo("Wrap\n  payload= \"x\"\n");
    }

    @Test
    @DisplayName("escapes string and character leaves and renders primitive arrays element-wise")
    void dumpsEscapedAndArrayLeaves() {
        final String text = "a\"b\n" + Character.toString(7) + "😀" + Character.toString(0xD83D);
        final RecordFixtures.LeafBox box = new RecordFixtures.LeafBox(text, '\'', new int[]{1, 2, 3});

        assertThat(RecordFixtures.TREES.dump(box)).isEqualTo(
                "LeafBox(text=\"a\\\"b\\n\\u{0007}😀\\u{D83D}\", character='\\'', mask=[1, 2, 3])\n");
        assertThat(RecordFixtures.TREES.dump(new RecordFixtures.LeafBox("x", '"', new int[0])))
                .isEqualTo("LeafBox(text=\"x\", character='\\\"', mask=[])\n");
    }

    @Test
    @DisplayName("independently built equal trees produce byte-for-byte identical dumps")
    void dumpsDeterministically() {
        final RecordFixtures.Expr first = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Num(2));
        final RecordFixtures.Expr second = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Num(2));

        assertThat(RecordFixtures.TREES.dump(first)).isEqualTo(RecordFixtures.TREES.dump(second));
        assertThat(RecordFixtures.TREES.dump(first)).isEqualTo(RecordFixtures.TREES.dump(first));
    }
}
