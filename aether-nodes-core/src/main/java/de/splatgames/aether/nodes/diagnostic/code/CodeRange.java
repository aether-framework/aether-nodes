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

package de.splatgames.aether.nodes.diagnostic.code;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Assigns an inclusive numeric code interval to a human-readable category.
 *
 * <p>Endpoints are between one and 9,999. Instances are immutable and thread-safe.
 *
 * @param first the inclusive first numeric suffix
 * @param last the inclusive last numeric suffix
 * @param category the non-blank category of at most 120 UTF-16 units
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpace#rangeOf(DiagnosticCode)
 */
public record CodeRange(@Range(from = 1, to = 9_999) int first,
                        @Range(from = 1, to = 9_999) int last,
                        @NotNull String category) {

    /**
     * Validates ordered endpoints and a bounded category.
     *
     * @throws NullPointerException if {@code category} is {@code null}
     * @throws IllegalArgumentException if the endpoints are outside {@code 1..9999}, are reversed, or the category is
     *         blank or longer than 120 UTF-16 units
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CodeRange {
        Objects.requireNonNull(category, "category");
        if (first < 1 || last > 9_999 || first > last) {
            throw new IllegalArgumentException("invalid code range " + first + ".." + last);
        }
        if (category.isBlank() || category.length() > 120) {
            throw new IllegalArgumentException("invalid code range category: " + category);
        }
    }

    /**
     * Reports whether a number lies between both inclusive endpoints.
     *
     * @param number any numeric suffix to test
     * @return {@code true} when {@code first <= number <= last}
     */
    @Contract(pure = true)
    public boolean contains(final int number) {
        return number >= this.first && number <= this.last;
    }
}
