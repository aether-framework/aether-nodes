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

/**
 * Selects the direction in which dataflow facts cross control-flow edges.
 *
 * <p>The two-value set is frozen: exhaustive switches remain exhaustive in later releases. Choosing the direction that
 * matches the transfer semantics also selects the worklist priority that reaches a fixpoint efficiently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowAnalysis#direction()
 */
public enum Direction {

    /**
     * Facts flow from the entry along edges, as in reaching-definitions and constant-propagation analyses.
     */
    FORWARD,

    /**
     * Facts flow from successor-free blocks against edges, as in liveness and very-busy-expression analyses.
     */
    BACKWARD
}
