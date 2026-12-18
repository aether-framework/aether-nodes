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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Defines the small immutable instruction language shared by CFG tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface TestInst permits TestInst.Const, TestInst.Add, TestInst.Less, TestInst.Jump, TestInst.Branch,
        TestInst.Switch, TestInst.Return {

    /**
     * Produces one integer constant.
     *
     * @param value the literal value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(long value) implements TestInst {
    }

    /**
     * Adds two value operands and produces one result.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull ValueId left, @NotNull ValueId right) implements TestInst {

        /**
         * Validates both operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Compares two value operands and produces one result.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Less(@NotNull ValueId left, @NotNull ValueId right) implements TestInst {

        /**
         * Validates both operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Less {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Terminates a block with one unconditional call.
     *
     * @param target the target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements TestInst {

        /**
         * Validates the target call.
         *
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Jump {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Terminates a block with two ordered conditional calls.
     *
     * @param condition the condition value
     * @param whenTrue the call selected for a true condition
     * @param whenFalse the call selected for a false condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull ValueId condition,
            @NotNull BlockCall whenTrue,
            @NotNull BlockCall whenFalse) implements TestInst {

        /**
         * Validates the condition and both calls.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Branch {
            Objects.requireNonNull(condition, "condition");
            Objects.requireNonNull(whenTrue, "whenTrue");
            Objects.requireNonNull(whenFalse, "whenFalse");
        }
    }

    /**
     * Terminates a block through an ordered sequence of calls.
     *
     * @param targets the ordered target calls
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Switch(@NotNull @Unmodifiable List<BlockCall> targets) implements TestInst {

        /**
         * Copies the ordered calls.
         *
         * @throws NullPointerException if the list or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Switch {
            targets = List.copyOf(targets);
        }
    }

    /**
     * Terminates a block by returning one value.
     *
     * @param value the returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull ValueId value) implements TestInst {

        /**
         * Validates the returned value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Return {
            Objects.requireNonNull(value, "value");
        }
    }
}
