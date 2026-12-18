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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses the deliberately small size grammar accepted by the {@code forkHeap} Maven parameter.
 *
 * <p>The parser accepts one to nineteen ASCII digits followed by an optional binary {@code k}, {@code m}, or {@code g}
 * suffix, ignoring suffix case. A suffix-free value denotes bytes. The minimum is 16 MiB, matching the isolation
 * process's minimum heap limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForkHeap {

    /**
     * Smallest heap accepted by the isolation process.
     */
    private static final long MINIMUM_BYTES = 16L * 1_024L * 1_024L;

    /**
     * Prevents construction of the stateless parser.
     */
    private ForkHeap() {
    }

    /**
     * Parses one Maven heap-size value into bytes.
     *
     * @param text digits with an optional binary unit suffix
     * @return parsed byte count, at least 16 MiB
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text violates the grammar, overflows, or denotes less than 16 MiB
     */
    static long parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw malformed(text);
        }

        final int length = text.length();
        final char last = text.charAt(length - 1);
        final long multiplier;
        final int digitCount;
        switch (last) {
            case 'k', 'K' -> {
                multiplier = 1_024L;
                digitCount = length - 1;
            }
            case 'm', 'M' -> {
                multiplier = 1_024L * 1_024L;
                digitCount = length - 1;
            }
            case 'g', 'G' -> {
                multiplier = 1_024L * 1_024L * 1_024L;
                digitCount = length - 1;
            }
            default -> {
                multiplier = 1L;
                digitCount = length;
            }
        }
        if (digitCount < 1 || digitCount > 19) {
            throw malformed(text);
        }
        for (int index = 0; index < digitCount; index++) {
            final char digit = text.charAt(index);
            if (digit < '0' || digit > '9') {
                throw malformed(text);
            }
        }

        final long value;
        try {
            final long magnitude = Long.parseLong(text, 0, digitCount, 10);
            value = Math.multiplyExact(magnitude, multiplier);
        } catch (final NumberFormatException | ArithmeticException failure) {
            throw malformed(text);
        }
        if (value < MINIMUM_BYTES) {
            throw new IllegalArgumentException("invalid forkHeap \"" + text + "\": the minimum is 16m");
        }
        return value;
    }

    /**
     * Creates the stable grammar-error exception for one value.
     *
     * @param text rejected text
     * @return grammar-error exception
     */
    @NotNull
    private static IllegalArgumentException malformed(@NotNull final String text) {
        return new IllegalArgumentException(
                "invalid forkHeap \"" + text + "\": expected a size such as 512m or 2g");
    }
}
