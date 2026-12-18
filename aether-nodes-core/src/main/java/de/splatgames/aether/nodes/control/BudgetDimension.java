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

package de.splatgames.aether.nodes.control;

/**
 * Identifies the resource dimension that exhausted a {@link Budget}.
 *
 * <p>The constant set and its declaration order are permanently closed. Exhaustive switches may cover all four
 * dimensions without a default branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BudgetExceededException#dimension()
 */
public enum BudgetDimension {

    /**
     * Work steps charged by {@link Budget#step()} or {@link Budget#tryChargeSteps(long)}.
     */
    STEPS,

    /**
     * Active nesting levels entered through {@link Budget#enter()}.
     */
    DEPTH,

    /**
     * Language-defined size units charged through {@link Budget#charge(long)}.
     */
    SIZE,

    /**
     * Wall-clock timeout measured by the budget's monotonic nanosecond clock.
     */
    TIME
}
