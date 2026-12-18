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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the small control-flow instruction set used by pass tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface PassInst permits PassInst.Nop, PassInst.Jump, PassInst.Branch, PassInst.Return {

    /**
     * Represents a non-terminating instruction with one test label.
     *
     * @param label deterministic payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Nop(@NotNull String label) implements PassInst {
    }

    /**
     * Transfers control to one target.
     *
     * @param target target block call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements PassInst {
    }

    /**
     * Transfers control to two ordered targets.
     *
     * @param whenTrue first target
     * @param whenFalse second target
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull BlockCall whenTrue, @NotNull BlockCall whenFalse) implements PassInst {
    }

    /**
     * Terminates a function without a value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return() implements PassInst {
    }
}
