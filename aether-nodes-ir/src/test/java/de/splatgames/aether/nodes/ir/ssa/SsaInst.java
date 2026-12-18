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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Defines the immutable instruction language shared by SSA tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface SsaInst permits SsaInst.Const, SsaInst.Add, SsaInst.Sub, SsaInst.Less, SsaInst.Undef,
        SsaInst.Jump, SsaInst.Branch, SsaInst.Switch, SsaInst.Return {

    /**
     * Produces one integer constant.
     *
     * @param value the literal value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(long value) implements SsaInst {
    }

    /**
     * Adds two values.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull ValueId left, @NotNull ValueId right) implements SsaInst {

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
     * Subtracts the right value from the left value.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sub(@NotNull ValueId left, @NotNull ValueId right) implements SsaInst {

        /**
         * Validates both operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sub {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Produces one-or-zero according to signed less-than comparison.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Less(@NotNull ValueId left, @NotNull ValueId right) implements SsaInst {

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
     * Produces the test language's undefined value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Undef() implements SsaInst {
    }

    /**
     * Transfers control through one call.
     *
     * @param target the target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements SsaInst {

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
     * Transfers control through one of two ordered calls.
     *
     * @param condition the nonzero-is-true condition
     * @param whenTrue the true target call
     * @param whenFalse the false target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull ValueId condition,
            @NotNull BlockCall whenTrue,
            @NotNull BlockCall whenFalse) implements SsaInst {

        /**
         * Validates the condition and target calls.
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
     * Transfers control through the first listed call in interpreter fixtures.
     *
     * @param targets the ordered target calls
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Switch(@NotNull @Unmodifiable List<BlockCall> targets) implements SsaInst {

        /**
         * Copies the target-call list.
         *
         * @throws NullPointerException if the list or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Switch {
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        }
    }

    /**
     * Terminates execution with one value.
     *
     * @param value the returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull ValueId value) implements SsaInst {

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
