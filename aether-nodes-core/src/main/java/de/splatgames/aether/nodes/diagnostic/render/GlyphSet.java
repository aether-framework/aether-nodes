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
 * Selects the glyph repertoire used to render controls and otherwise unsupported marks.
 *
 * <p>The set is frozen: no constant is ever added. Exhaustive switches over the two forms remain exhaustive. Both
 * forms preserve ordinary source characters; {@link #ASCII} changes renderer-owned decorations, control pictures and
 * dotted-circle fallbacks to US-ASCII spellings.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextWidth
 */
public enum GlyphSet {

    /**
     * Uses box-drawing characters, control pictures and the dotted circle where a renderer needs them.
     */
    UNICODE,

    /**
     * Uses US-ASCII alternatives for every glyph introduced by a renderer.
     */
    ASCII
}
