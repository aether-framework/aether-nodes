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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

/**
 * States how authoritatively a class oracle answered a lookup.
 *
 * <p>{@link #ABSENT} is a claim that the class does not exist in the source's world. {@link #UNKNOWN} makes no such
 * claim: the source may not cover the name, or the class may exist but be impossible to describe. Callers can
 * therefore continue speculative resolution after an unknown answer while treating an absent answer as final for that
 * source.
 *
 * <p>The constant set is closed forever, and switches over it may be exhaustive.
 *
 * <h2>Thread safety</h2>
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassInfo#status()
 */
public enum LookupStatus {

    /**
     * The oracle found the class and supplied its description.
     */
    PRESENT,

    /**
     * The oracle authoritatively determined that the class does not exist.
     */
    ABSENT,

    /**
     * The oracle could not decide whether the class exists or could not describe it.
     */
    UNKNOWN
}
