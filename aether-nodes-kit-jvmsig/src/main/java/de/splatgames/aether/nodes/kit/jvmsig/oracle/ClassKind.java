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
 * Distinguishes JVM classes from JVM interfaces.
 *
 * <p>Annotation types are interfaces. Enum and record declarations are classes; {@link ClassInfo#isEnum()} separately
 * identifies enum declarations. The constant set is closed forever, and switches over it may be exhaustive.
 *
 * <h2>Thread safety</h2>
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel.Kind
 */
public enum ClassKind {

    /**
     * A class, including an enum or record declaration.
     */
    CLASS,

    /**
     * An interface, including an annotation type.
     */
    INTERFACE
}
