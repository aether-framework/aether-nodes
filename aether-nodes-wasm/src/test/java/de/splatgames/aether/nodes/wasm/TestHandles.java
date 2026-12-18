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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.NotNull;

/**
 * Creates package-owned handles for type tests until the module builder supplies them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestHandles {

    /**
     * Prevents construction of the test factory.
     */
    private TestHandles() {
    }

    /**
     * Creates a defined-type handle with a literal serial and debug name in the default test builder.
     *
     * @param serial the deterministic test serial
     * @param debugName the debug name
     * @return a fresh identity handle
     * @throws NullPointerException if {@code debugName} is {@code null}
     */
    @NotNull
    public static TypeHandle type(final int serial, @NotNull final String debugName) {
        return type(0, serial, debugName);
    }

    /**
     * Creates a defined-type handle with literal builder and serial identities.
     *
     * @param builderId the test builder identifier
     * @param serial the deterministic test serial
     * @param debugName the debug name
     * @return a fresh identity handle
     * @throws NullPointerException if {@code debugName} is {@code null}
     */
    @NotNull
    public static TypeHandle type(final long builderId, final int serial, @NotNull final String debugName) {
        return new TypeHandle(builderId, serial, debugName);
    }
}
