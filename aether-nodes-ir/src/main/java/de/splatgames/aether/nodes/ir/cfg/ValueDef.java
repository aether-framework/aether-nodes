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
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the unique definition site of a CFG value.
 *
 * <p>The permitted set is permanently closed: every value is either a block parameter or an instruction result.
 * Parameter and result positions can shift when the CFG shape changes, so a definition is a snapshot and must not be
 * cached across mutations. Values are immutable and safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cfg#definition(ValueId)
 */
public sealed interface ValueDef permits ValueDef.Parameter, ValueDef.Result {

    /**
     * Describes a value introduced by one ordered block parameter.
     *
     * @param block the block that introduces the value
     * @param index the parameter position in that block
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Parameter(@NotNull BlockId block,
            @Range(from = 0, to = Integer.MAX_VALUE) int index) implements ValueDef {

        /**
         * Validates the block and non-negative parameter position.
         *
         * @throws NullPointerException if {@code block} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parameter {
            Objects.requireNonNull(block, "block");
            if (index < 0) {
                throw new IllegalArgumentException("parameter index must not be negative: " + index);
            }
        }
    }

    /**
     * Describes a value produced by one ordered instruction result.
     *
     * @param instruction the instruction that produces the value
     * @param index the result position on that instruction
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull InstId instruction,
            @Range(from = 0, to = Integer.MAX_VALUE) int index) implements ValueDef {

        /**
         * Validates the instruction and non-negative result position.
         *
         * @throws NullPointerException if {@code instruction} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            Objects.requireNonNull(instruction, "instruction");
            if (index < 0) {
                throw new IllegalArgumentException("result index must not be negative: " + index);
            }
        }
    }
}
