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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Defines immutable arithmetic and control instructions used by structuring tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface StructInst permits StructInst.Const, StructInst.Add, StructInst.Less, StructInst.Jump,
        StructInst.Branch, StructInst.Switch, StructInst.Return, StructInst.Trap {

    /**
     * Produces one signed integer constant.
     *
     * @param value the produced value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(long value) implements StructInst {
    }

    /**
     * Produces the sum of two values.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull ValueId left, @NotNull ValueId right) implements StructInst {
    }

    /**
     * Produces one when the left value is less than the right and zero otherwise.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Less(@NotNull ValueId left, @NotNull ValueId right) implements StructInst {
    }

    /**
     * Transfers control through one block call.
     *
     * @param target the target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements StructInst {
    }

    /**
     * Transfers to one of two ordered block calls.
     *
     * @param condition the non-zero true condition
     * @param whenTrue successor index zero
     * @param whenFalse successor index one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull ValueId condition,
            @NotNull BlockCall whenTrue,
            @NotNull BlockCall whenFalse) implements StructInst {
    }

    /**
     * Transfers by a zero-based selector, defaulting to the last target.
     *
     * @param selector the selector value
     * @param targets the non-empty ordered target calls
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Switch(@NotNull ValueId selector,
            @NotNull @Unmodifiable List<BlockCall> targets) implements StructInst {
    }

    /**
     * Returns one value from the function.
     *
     * @param value the returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull ValueId value) implements StructInst {
    }

    /**
     * Traps without a successor or return value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Trap() implements StructInst {
    }
}
