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

package de.splatgames.aether.nodes.process.isolation.limit;

import de.splatgames.aether.nodes.process.isolation.task.TaskContext;

/**
 * Identifies a deterministic cooperative limit exceeded by an isolated task.
 *
 * <p>Deadline and cancellation outcomes are deliberately absent. The host classifies wall-clock expiry separately, and
 * request cancellation is a protocol error rather than a budget result. Enum values are immutable and thread-safe.
 * Additional cooperative limit kinds may be added in later releases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolationBudget
 * @see TaskContext#exceeded(BudgetKind)
 */
public enum BudgetKind {

    /**
     * Maximum charged work steps.
     */
    STEPS,

    /**
     * Maximum evaluator call depth.
     */
    CALL_DEPTH,

    /**
     * Maximum charged allocation units.
     */
    ALLOCATION,

    /**
     * Maximum task-defined output units.
     */
    OUTPUT,

    /**
     * Task-defined cycle detection limit.
     */
    CYCLE
}
