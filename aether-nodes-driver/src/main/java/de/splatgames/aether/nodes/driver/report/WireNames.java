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

package de.splatgames.aether.nodes.driver.report;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;

/**
 * Centralizes lower-case kebab spellings used by driver diagnostic wire formats.
 *
 * <p>The same diagnostic enum spellings are maintained independently by
 * {@code de.splatgames.aether.nodes.process.isolation.internal.wire.DiagnosticWireCodec}, because that codec is
 * package-private in another module. A spelling change must update both copies and their literal-table tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireNames {

    /**
     * Prevents construction of the stateless namespace.
     */
    private WireNames() {
    }

    /**
     * Converts an enum constant name to its locale-independent wire spelling.
     *
     * @param value constant to spell
     * @return lower-case name with underscores replaced by hyphens
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String kebab(@NotNull final Enum<?> value) {
        Objects.requireNonNull(value, "value");
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Finds the constant whose wire spelling exactly equals the supplied text.
     *
     * <p>The scan deliberately derives names from all current constants instead of freezing a switch, so an added enum
     * constant acquires the corresponding mechanical spelling automatically.
     *
     * @param <E> enum type
     * @param type enum class to inspect
     * @param text exact lower-case kebab spelling
     * @return the matching constant, or {@code null} when the spelling is unknown
     * @throws NullPointerException if {@code type} or {@code text} is {@code null}
     */
    @Nullable
    static <E extends Enum<E>> E parse(@NotNull final Class<E> type, @NotNull final String text) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        final E[] constants = Objects.requireNonNull(type.getEnumConstants(), "type is not an enum: " + type.getName());
        for (final E constant : constants) {
            if (kebab(constant).equals(text)) {
                return constant;
            }
        }
        return null;
    }
}
