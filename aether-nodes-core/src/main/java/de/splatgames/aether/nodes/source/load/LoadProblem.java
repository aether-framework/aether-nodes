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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes why source bytes could not be loaded.
 *
 * <p>The display name is supplied by the caller and is not interpreted as a path. Byte offsets count from the first
 * input byte, including a byte-order mark stripped before decoding. An offset of {@code -1} means that no byte position
 * applies. Input-size failures use the configured limit. Decoded-text capacity failures use the byte offset at
 * which output capacity was exhausted, and unexpected marks use zero.
 *
 * <h2>Strict decoding</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=decodeStrictly :
 * final byte[] bytes = {'a', (byte) 0xC3, 'b'};
 * final LoadResult result = SourceLoader.strict().decode("memory", bytes);
 * final LoadProblem problem = ((LoadResult.Failed) result).problem();
 * // MALFORMED_INPUT at byte 1
 * return problem.kind() + " at byte " + problem.byteOffset();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Details</h2>
 * Problems returned by {@link SourceLoader} contain at most sixteen offending bytes as upper-case hexadecimal pairs.
 * A truncated offending-byte rendering ends with {@code " ..."}; other stable, loader-defined details have no
 * trailing period. A decoding error reported while a decoder flushes has a stable end-of-input phrase instead of
 * bytes. Size and byte-order-mark details are stable, locale-independent phrases. A general I/O detail includes the
 * exception class and may include an operating-system message; that operating-system portion is not a stable API
 * value and can contain terminal punctuation.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param name the caller-supplied display name
 * @param kind the failure category
 * @param byteOffset the byte offset, or {@code -1} when no offset applies
 * @param detail the short human-readable detail, with {@code " ..."} only for truncated offending bytes
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LoadResult
 */
public record LoadProblem(@NotNull String name,
                          @NotNull Kind kind,
                          @Range(from = -1, to = Long.MAX_VALUE) long byteOffset,
                          @NotNull String detail) {

    /**
     * Validates and creates a loading problem.
     *
     * @throws NullPointerException if {@code name}, {@code kind} or {@code detail} is {@code null}
     * @throws IllegalArgumentException if {@code byteOffset} is below {@code -1}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LoadProblem {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(detail, "detail");
        if (byteOffset < -1) {
            throw new IllegalArgumentException("byteOffset must not be below -1: " + byteOffset);
        }
    }

    /**
     * Classifies source-loading failures.
     *
     * <p>The constant set is closed forever so callers may use exhaustive switches.
     *
     * <h2>Thread safety</h2>
     * Enum constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see LoadProblem#kind()
     */
    public enum Kind {

        /**
         * Indicates that opening, reading or closing a source failed with an I/O exception.
         */
        IO,

        /**
         * Indicates that the input exceeds the configured limit or decoded text cannot fit in a {@link String}.
         */
        TOO_LARGE,

        /**
         * Indicates a byte sequence that is not well-formed for the selected charset.
         */
        MALFORMED_INPUT,

        /**
         * Indicates a byte sequence that the selected charset cannot map to text.
         */
        UNMAPPABLE_CHARACTER,

        /**
         * Indicates a leading byte-order mark that contradicts the configured charset.
         */
        UNEXPECTED_BYTE_ORDER_MARK
    }
}
