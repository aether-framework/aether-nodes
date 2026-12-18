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
import org.jetbrains.annotations.Nullable;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Converts Maven's reproducible-build timestamp forms to {@code SOURCE_DATE_EPOCH} seconds.
 *
 * <p>The accepted numeric grammar is non-empty ASCII decimal digits. ISO-8601 date-times require an explicit offset.
 * Missing values and one-character non-numeric values disable conversion, matching Maven's timestamp ordering. The
 * stateless conversion is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutputTimestamp {

    /**
     * Prevents construction of the stateless converter.
     */
    private OutputTimestamp() {
    }

    /**
     * Converts a Maven output timestamp to signed decimal epoch seconds.
     *
     * @param value epoch seconds, an ISO-8601 date-time with offset, or {@code null}
     * @return normalized epoch seconds, or {@code null} when timestamp conversion is disabled
     * @throws IllegalArgumentException if a numeric value overflows or a non-disabled value is not an ISO date-time
     */
    @Nullable
    static String sourceDateEpoch(@Nullable final String value) {
        if (value == null) {
            return null;
        }
        if (isAsciiDigits(value)) {
            try {
                return Long.toString(Long.parseLong(value));
            } catch (final NumberFormatException failure) {
                throw invalid(value, failure);
            }
        }
        if (value.length() < 2) {
            return null;
        }
        try {
            final long epochSecond = OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .toInstant().getEpochSecond();
            return Long.toString(epochSecond);
        } catch (final DateTimeParseException failure) {
            throw invalid(value, failure);
        }
    }

    /**
     * Tests the non-empty ASCII decimal grammar used for epoch seconds.
     *
     * @param value candidate timestamp
     * @return whether every character is an ASCII digit and at least one character exists
     */
    private static boolean isAsciiDigits(@NotNull final String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (current < '0' || current > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Creates the stable Maven-facing validation failure.
     *
     * @param value rejected timestamp
     * @param cause parser failure
     * @return actionable validation exception
     */
    @NotNull
    private static IllegalArgumentException invalid(@NotNull final String value,
            @NotNull final RuntimeException cause) {
        return new IllegalArgumentException(
                "invalid outputTimestamp \"" + value
                        + "\": expected epoch seconds or an ISO-8601 date-time with offset such as "
                        + "2026-01-01T00:00:00Z",
                cause);
    }
}
