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

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the shared oracle that deliberately knows nothing.
 *
 * <h2>Thread safety</h2>
 * <p>The singleton is immutable, deterministic, and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#none()
 */
final class NoneOracle implements ClassOracle {

    /**
     * The one stateless instance.
     */
    static final ClassOracle INSTANCE = new NoneOracle();

    /**
     * Creates the singleton during class initialization.
     */
    private NoneOracle() {
    }

    /**
     * Returns an unknown answer after validating the requested name.
     *
     * @param internalName the internal name to validate
     * @return an unknown answer for the exact name
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        return ClassInfo.unknown(checkedName);
    }

    /**
     * Returns the factory expression that identifies the singleton.
     *
     * @return {@code ClassOracle.none()}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ClassOracle.none()";
    }
}
