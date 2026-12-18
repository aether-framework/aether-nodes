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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the compact instruction language used by dataflow tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface DfInst permits DfInst.Const, DfInst.Add, DfInst.Use, DfInst.Jump, DfInst.Branch, DfInst.Return {

    /**
     * Produces one integer constant.
     *
     * @param value the literal value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(int value) implements DfInst {
    }

    /**
     * Produces the sum of two values.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull ValueId left, @NotNull ValueId right) implements DfInst {
    }

    /**
     * Consumes one value without producing a result.
     *
     * @param value the consumed value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Use(@NotNull ValueId value) implements DfInst {
    }

    /**
     * Transfers control through one block call.
     *
     * @param target the target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements DfInst {
    }

    /**
     * Transfers control through one of two ordered block calls.
     *
     * @param condition the branch condition
     * @param whenTrue the first target call
     * @param whenFalse the second target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull ValueId condition,
            @NotNull BlockCall whenTrue,
            @NotNull BlockCall whenFalse) implements DfInst {
    }

    /**
     * Returns one value and has no successors.
     *
     * @param value the returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull ValueId value) implements DfInst {
    }
}
