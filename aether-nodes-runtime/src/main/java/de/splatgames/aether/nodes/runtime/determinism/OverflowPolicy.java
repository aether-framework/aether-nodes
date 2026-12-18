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

package de.splatgames.aether.nodes.runtime.determinism;

/**
 * Selects the result of an integer operation whose exact mathematical value is outside its result type.
 *
 * <p>The permitted values are frozen. Languages may store a policy by name when persistence is required; they must not
 * derive a persistent encoding or hash from an enum ordinal.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GuestMath
 */
public enum OverflowPolicy {

    /**
     * Uses Java's two's-complement operator result, discarding high bits.
     */
    WRAP,

    /**
     * Rejects an out-of-range exact result with an {@link ArithmeticException}.
     */
    TRAP,

    /**
     * Clamps an out-of-range exact result to the nearest boundary of the result type.
     */
    SATURATE
}
