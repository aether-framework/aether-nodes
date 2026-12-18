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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies class-file bytes by JVM internal name without loading classes.
 *
 * <h2>Usage</h2>
 * <p>A map of class files produced by an in-memory compiler can be exposed directly:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classBytesOracle :
 * final ClassOracle project = ClassOracle.fromClassBytes(compiled::get);
 * final ClassInfo api = project.lookup("com/example/Api");
 * // api.status()             -> LookupStatus.PRESENT
 * // api.typeParameterCount() -> 1
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>Implementations return {@code null}, rather than throwing, for names outside their world. They do not load or
 * initialize classes. Equal names produce equal bytes during one run, and reading has no externally visible side
 * effect. The framework neither modifies nor retains the returned array; a source that returns a shared array must not
 * mutate it after the call. One lookup performs work linear in the supplied class file.
 *
 * <p>An exception thrown by an implementation propagates unchanged.
 *
 * <h2>Thread safety</h2>
 * <p>Implementations must be thread-safe and deterministic for their lifetime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#fromClassBytes(ClassBytesSource)
 */
@FunctionalInterface
public interface ClassBytesSource {

    /**
     * Reads the complete class file for an internal name.
     *
     * @param internalName the slash-separated JVM internal name, such as {@code java/util/Map$Entry}
     * @return the class-file bytes, or {@code null} when the source does not have the class
     * @throws NullPointerException if the implementation rejects a {@code null} name
     * @throws RuntimeException if the implementation fails while reading an available class
     */
    @ApiStatus.OverrideOnly
    @Nullable
    byte[] read(@NotNull final String internalName);
}
