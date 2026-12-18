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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.testkit.Expect;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies record parsing, iterative evaluation, rewriting and deep-tree behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalcTreesTest {

    @Test
    @DisplayName("the value grammar builds records in operator precedence order")
    void parsesIntoRecords() {
        final CalcTrees.Expr actual = CalcTrees.parse("1 + 2 * -3").valueOrThrow();
        final CalcTrees.Expr expected = new CalcTrees.Add(
                new CalcTrees.Num(1),
                new CalcTrees.Mul(new CalcTrees.Num(2), new CalcTrees.Neg(new CalcTrees.Num(3))));

        Expect.expect("""
                Add
                  left: Num(value=1)
                  right: Mul
                    left: Num(value=2)
                    right: Neg
                      operand: Num(value=3)
                """).assertMatches(CalcTrees.TREES.dump(actual));
        assertTrue(CalcTrees.TREES.equal(expected, actual));
    }

    @Test
    @DisplayName("an iterative fold evaluates every expression variant")
    void evaluatesByFold() {
        final CalcTrees.Expr expression = CalcTrees.parse("1 + 2 * -3").valueOrThrow();

        assertEquals(-5L, CalcTrees.evaluate(expression));
    }

    @Test
    @DisplayName("bottom-up rewriting preserves identity when no constant rule matches")
    void foldKeepsIdentity() {
        final CalcTrees.Expr expression = CalcTrees.parse("1 + 2 * -3").valueOrThrow();

        assertSame(expression, CalcTrees.fold(expression));
    }

    @Test
    @DisplayName("bottom-up rewriting folds multiplication before addition and supports subtraction")
    void foldsConstants() {
        final CalcTrees.Expr addition = CalcTrees.fold(CalcTrees.parse("1 + 2 * 3").valueOrThrow());
        final CalcTrees.Expr subtraction = CalcTrees.fold(CalcTrees.parse("5 - 7").valueOrThrow());

        assertAll(
                () -> assertEquals(new CalcTrees.Num(7), addition),
                () -> assertEquals(new CalcTrees.Num(-2), subtraction));
    }

    @Test
    @DisplayName("a missing right operand becomes an explicit recovery record")
    void missingOperandBecomesMissing() {
        final LanguageResult<CalcTrees.Expr> result = CalcTrees.parse("1 +");
        final CalcTrees.Expr expected = new CalcTrees.Add(new CalcTrees.Num(1), new CalcTrees.Missing());

        assertAll(
                () -> assertTrue(result.hasErrors()),
                () -> assertTrue(CalcTrees.TREES.equal(expected, result.value())));
    }

    @Test
    @DisplayName("empty input reports an error without inventing an expression root")
    void emptyInputHasNoTree() {
        final LanguageResult<CalcTrees.Expr> result = CalcTrees.parse("");

        assertAll(
                () -> assertNull(result.value()),
                () -> assertTrue(result.hasErrors()));
    }

    @Test
    @DisplayName("a one-hundred-thousand-node chain is evaluated, compared and collected iteratively")
    void deepChainNeedsNoStack() {
        final CalcTrees.Expr deep = CalcTrees.chain(100_000);
        final CalcTrees.Expr equal = CalcTrees.chain(100_000);

        assertAll(
                () -> assertEquals(100_000L, CalcTrees.evaluate(deep)),
                () -> assertTrue(CalcTrees.TREES.equal(deep, equal)),
                () -> assertEquals(100_001, CalcTrees.TREES.traversal().collect(deep, CalcTrees.Num.class).size()));
    }

    @Test
    @DisplayName("a negative chain length is rejected")
    void negativeChainLengthIsRejected() {
        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class, () -> CalcTrees.chain(-1));

        assertEquals("length must be non-negative: -1", failure.getMessage());
    }

    @Test
    @DisplayName("public record-tree entry points reject null arguments")
    void nullArgumentsAreRejected() {
        @Nullable final String text = null;
        @Nullable final CalcTrees.Expr expression = null;

        assertAll(
                () -> assertEquals("text", assertThrows(
                        NullPointerException.class, () -> CalcTrees.parse(text)).getMessage()),
                () -> assertEquals("root", assertThrows(
                        NullPointerException.class, () -> CalcTrees.evaluate(expression)).getMessage()),
                () -> assertEquals("root", assertThrows(
                        NullPointerException.class, () -> CalcTrees.fold(expression)).getMessage()));
    }
}
