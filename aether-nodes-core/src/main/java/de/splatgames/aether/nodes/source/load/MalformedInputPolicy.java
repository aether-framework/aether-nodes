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

/**
 * Selects whether byte-decoding errors stop loading or become replacement characters.
 *
 * <p>The constant set is closed forever so callers may use exhaustive switches. Both malformed byte sequences and
 * bytes that the selected charset cannot map are governed by the same policy.
 *
 * <h2>Replacement</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=replaceMalformedBytes :
 * final byte[] bytes = {'a', (byte) 0xC3, 'b'};
 * final LoadResult result = SourceLoader.strict()
 *         .withMalformedInput(MalformedInputPolicy.REPLACE)
 *         .decode("memory", bytes);
 * final LoadResult.Loaded loaded = (LoadResult.Loaded) result;
 * // "a�b", true
 * return loaded.text().asString() + ", " + loaded.replacedMalformedInput();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceLoader#withMalformedInput(MalformedInputPolicy)
 */
public enum MalformedInputPolicy {

    /**
     * Stops at the first decoding error and returns a {@link LoadResult.Failed} value.
     *
     * <p>The problem distinguishes malformed input from an unmappable character and records the first byte of the
     * offending sequence.
     */
    REPORT,

    /**
     * Replaces every decoding error with U+FFFD and completes loading.
     *
     * <p>The resulting text is the same as decoding with {@link java.nio.charset.CodingErrorAction#REPLACE}.
     * {@link LoadResult.Loaded#replacedMalformedInput()} is {@code true} exactly when decoding inserted at least one
     * replacement. A correctly encoded U+FFFD in the input does not set the flag.
     */
    REPLACE
}
