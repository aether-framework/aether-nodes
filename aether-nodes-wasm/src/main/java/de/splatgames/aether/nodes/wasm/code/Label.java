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

package de.splatgames.aether.nodes.wasm.code;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies one structured-control target in a WebAssembly function body.
 *
 * <p>Code builders create labels. A label remains valid only while its structured instruction is open and only in the
 * body that created it. Every code builder rejects a caller-created, closed or foreign label with a build exception.
 * Equality and hashing use object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockCodeBuilder#breakLabel()
 */
public final class Label {

    /**
     * Creates an identity token for a code builder.
     *
     * <p>Framework code invokes the constructor when opening structured control. Direct invocation creates a label that
     * no code builder owns and therefore every code builder rejects.
     */
    @ApiStatus.Internal
    public Label() {
    }

    /**
     * Returns the bounded generic label spelling.
     *
     * @return {@code label}
     */
    @NotNull
    @Override
    public String toString() {
        return "label";
    }
}
