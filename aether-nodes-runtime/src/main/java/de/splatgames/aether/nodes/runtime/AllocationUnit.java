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

package de.splatgames.aether.nodes.runtime;

/**
 * Identifies the unit used by an allocation-limit abort.
 *
 * <p>The set of units is frozen. Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AllocationLimitExceeded
 */
public enum AllocationUnit {

    /**
     * Language-defined units charged explicitly through {@link ExecutionContext#allocate(long)}.
     */
    UNITS,

    /**
     * Heap bytes measured by an evaluator that supports the experimental heap guard.
     */
    HEAP_BYTES
}
