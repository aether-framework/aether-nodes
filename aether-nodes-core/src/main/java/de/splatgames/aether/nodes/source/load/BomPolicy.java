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

package de.splatgames.aether.nodes.source.load;

import de.splatgames.aether.nodes.source.text.SourceText;

/**
 * Selects how {@link SourceLoader} handles a leading byte-order mark.
 *
 * <p>The constant set is closed forever so callers may use exhaustive switches. A mark means one of the standard
 * UTF-8, UTF-16 big-endian, UTF-16 little-endian, UTF-32 big-endian or UTF-32 little-endian byte sequences. A partial
 * mark is ordinary input and is handled by the selected charset's decoder.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceLoader#withBomPolicy(BomPolicy)
 */
public enum BomPolicy {

    /**
     * Strips a mark matching the configured charset and rejects a mark for another Unicode encoding.
     *
     * <p>Both endian marks match generic UTF-16 and generic UTF-32. A matching generic charset is refined to the exact
     * endian variant before decoding. A charset without one of the standard marks matches no mark; use {@link #KEEP}
     * when such a charset must decode leading mark bytes verbatim.
     */
    STRIP_MATCHING,

    /**
     * Uses a leading mark to select an exact Unicode charset and strips the mark.
     *
     * <p>The selected charset overrides the configured charset. Without a mark, decoding uses the configured charset
     * and strips no bytes. The four-byte little-endian UTF-32 mark takes precedence over its two-byte UTF-16 prefix.
     */
    DETECT,

    /**
     * Passes every byte to the configured charset and records no stripped mark.
     *
     * <p>UTF-8 and the exact UTF-16 variants decode a leading mark as U+FEFF. Generic UTF-16 and UTF-32 consume their
     * own leading mark, while the exact UTF-32 variants also drop a leading U+FEFF. In every case
     * {@link SourceText#bomLength()} remains zero because the loader did not strip bytes.
     */
    KEEP
}
