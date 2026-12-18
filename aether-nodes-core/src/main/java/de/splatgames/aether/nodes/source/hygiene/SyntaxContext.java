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

package de.splatgames.aether.nodes.source.hygiene;

/**
 * Defines reserved syntax-context ids used by optional hygiene layers.
 *
 * <p>Contexts are {@code int} ids computed outside core. Core stores no per-token context. Every token not produced by
 * a hygienic expansion, including all root, included and synthetic text, uses {@link #ROOT}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Hygiene
 */
public final class SyntaxContext {

    /**
     * The context of ordinary, non-hygienic source text.
     */
    public static final int ROOT = 0;

    /**
     * Prevents construction of the constant holder.
     */
    private SyntaxContext() {
    }
}
