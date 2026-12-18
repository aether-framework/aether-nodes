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

package de.splatgames.aether.nodes.kit.jvmsig;

/**
 * Identifies the synthetic parameter prefix that a JVM constructor descriptor requires.
 *
 * <p>A plain constructor has exactly the parameters declared by its model. A non-static member-class constructor starts
 * with its enclosing instance, while an enum constructor starts with the constant name and ordinal. These synthetic
 * parameters occur in the descriptor but never in the generic method signature.
 *
 * <p>Local and anonymous classes have no shape because their enclosing context and captured values can add parameters
 * that are not derivable from their source-level declarations. The constant set is closed forever; switches over it may
 * be exhaustive.
 *
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel.Builder#constructor(ConstructorShape,
 * java.lang.constant.ClassDesc)
 */
public enum ConstructorShape {

    /**
     * Describes a top-level, static member, or record constructor.
     */
    PLAIN,

    /**
     * Describes a non-static member-class constructor whose descriptor starts with the enclosing instance.
     */
    INNER,

    /**
     * Describes an enum constructor whose descriptor starts with {@link String} and {@code int} parameters.
     */
    ENUM
}
