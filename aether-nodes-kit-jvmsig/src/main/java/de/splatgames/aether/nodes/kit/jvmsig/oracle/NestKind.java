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
 * Describes the nesting relation of a class.
 *
 * <p>The classification follows the class's own entry in the class-file {@code InnerClasses} attribute rather than
 * inferring nesting from a dollar sign in its binary name. The constant set is closed forever, and switches over it
 * may be exhaustive.
 *
 * <h2>Thread safety</h2>
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassInfo#nestKind()
 */
public enum NestKind {

    /**
     * A class whose class file has no {@code InnerClasses} entry for itself.
     */
    TOP_LEVEL,

    /**
     * A member class whose own entry names both an outer class and an inner name and carries {@code ACC_STATIC}.
     * Nested interfaces, annotation types, enums, and records have this kind even without a source-level
     * {@code static} modifier.
     */
    STATIC_MEMBER,

    /**
     * A non-static member class whose own entry names both an outer class and an inner name.
     * Its constructor takes the {@link de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape#INNER} shape.
     */
    INNER_MEMBER,

    /**
     * A local or anonymous class whose own entry omits the outer class or the inner name.
     * No constructor shape can be derived from this classification.
     */
    LOCAL_OR_ANONYMOUS,

    /**
     * A class whose nesting relation was not determined.
     */
    UNKNOWN
}
