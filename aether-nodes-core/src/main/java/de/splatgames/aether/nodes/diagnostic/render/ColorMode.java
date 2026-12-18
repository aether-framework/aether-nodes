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

package de.splatgames.aether.nodes.diagnostic.render;

/**
 * Controls whether a human renderer emits ANSI Select Graphic Rendition sequences.
 *
 * <p>The set is frozen: no constant is ever added, so exhaustive switches remain exhaustive. {@link #AUTO} resolves
 * the process environment once for each top-level render call. The other modes never consult the environment.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HumanRenderer.Builder#color(ColorMode)
 */
public enum ColorMode {

    /**
     * Enables colour only when the terminal probe permits it.
     */
    AUTO,

    /**
     * Emits configured colour sequences regardless of terminal state.
     */
    ALWAYS,

    /**
     * Emits no colour sequence.
     */
    NEVER
}
