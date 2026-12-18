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

package de.splatgames.aether.nodes.source.text;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Identifies a Language Server Protocol position encoding and its corresponding column unit.
 *
 * <p>The constant set and its declaration order are closed forever: no constant is ever added. Wire names follow the
 * exact lower-case strings defined by Language Server Protocol 3.17. A client's list is ordered from greatest to least
 * preference, while every server must support {@link #UTF_16} as its fallback.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=positionEncoding :
 * final PositionEncoding encoding = PositionEncoding.negotiate(
 *         List.of("utf-8", "utf-16"),
 *         EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16));
 * final SourceText text = SourceText.of("words.txt", "gr\u00FC\u00DFe\nwelt");
 * final LineMap lines = text.lines();
 * final int character = lines.column(5, encoding.columnUnit());
 * final int offset = lines.offsetOf(0, character, encoding.columnUnit());
 * // character is 7 UTF-8 bytes; offset is 5 UTF-16 code units.
 * return offset;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe. Negotiation reads but never modifies or retains either input
 * collection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ColumnUnit
 * @see LineMap#offsetOf(int, int, ColumnUnit)
 */
public enum PositionEncoding {

    /**
     * Uses UTF-8 bytes and the wire name {@code utf-8}.
     */
    UTF_8("utf-8", ColumnUnit.UTF8),

    /**
     * Uses UTF-16 code units and the wire name {@code utf-16}.
     */
    UTF_16("utf-16", ColumnUnit.UTF16),

    /**
     * Uses Unicode code points and the wire name {@code utf-32}.
     */
    UTF_32("utf-32", ColumnUnit.CODE_POINT);

    /**
     * Stores the exact lower-case protocol spelling.
     */
    @NotNull
    private final String lspName;

    /**
     * Stores the column interpretation used by line-map conversions.
     */
    @NotNull
    private final ColumnUnit columnUnit;

    /**
     * Associates an encoding with its protocol spelling and column interpretation.
     *
     * @param lspName the exact lower-case protocol spelling
     * @param columnUnit the corresponding line-map column unit
     */
    PositionEncoding(@NotNull final String lspName, @NotNull final ColumnUnit columnUnit) {
        this.lspName = lspName;
        this.columnUnit = columnUnit;
    }

    /**
     * Returns the exact lower-case Language Server Protocol wire name.
     *
     * @return {@code utf-8}, {@code utf-16} or {@code utf-32}
     */
    @NotNull
    @Contract(pure = true)
    public String lspName() {
        return this.lspName;
    }

    /**
     * Returns the unit used to interpret character positions in this encoding.
     *
     * @return the corresponding column unit
     */
    @NotNull
    @Contract(pure = true)
    public ColumnUnit columnUnit() {
        return this.columnUnit;
    }

    /**
     * Finds the encoding with an exact protocol wire name.
     *
     * <p>Matching is case-sensitive. Unknown spellings, including {@code UTF-8} and {@code utf8}, return {@code null}.
     *
     * @param name the wire name to match
     * @return the matching encoding, or {@code null} when the name is unknown
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static PositionEncoding findByLspName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final PositionEncoding encoding : values()) {
            if (encoding.lspName.equals(name)) {
                return encoding;
            }
        }
        return null;
    }

    /**
     * Selects the first client-preferred encoding supported by a server.
     *
     * <p>Every element of both collections is validated before selection, so a later {@code null} is rejected even when
     * an earlier client preference would match. Unknown names, unsupported encodings and duplicate names are skipped.
     * An empty list or a list without a match yields {@link #UTF_16}. The result depends only on client list order, not
     * on set iteration order.
     *
     * @param clientPreference exact wire names in decreasing client preference
     * @param supported encodings implemented by the server; must contain {@link #UTF_16}
     * @return the first mutually supported encoding, or {@link #UTF_16} when none matches
     * @throws NullPointerException if either collection is {@code null}, or either collection contains {@code null}
     * @throws IllegalArgumentException if {@code supported} does not contain {@link #UTF_16}
     */
    @NotNull
    @Contract(pure = true)
    public static PositionEncoding negotiate(@NotNull final List<String> clientPreference,
                                             @NotNull final Set<PositionEncoding> supported) {
        Objects.requireNonNull(clientPreference, "clientPreference");
        Objects.requireNonNull(supported, "supported");

        for (final String preference : clientPreference) {
            Objects.requireNonNull(preference, "clientPreference contains null");
        }
        for (final PositionEncoding encoding : supported) {
            Objects.requireNonNull(encoding, "supported contains null");
        }
        if (!supported.contains(UTF_16)) {
            throw new IllegalArgumentException(
                    "supported encodings must contain UTF_16: every language server supports utf-16");
        }

        for (final String preference : clientPreference) {
            final PositionEncoding encoding = findByLspName(preference);
            if (encoding != null && supported.contains(encoding)) {
                return encoding;
            }
        }
        return UTF_16;
    }
}
