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

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Maps semantic renderer roles to ANSI Select Graphic Rendition parameter text.
 *
 * <p>The returned value contains only the parameter portion, such as {@code 1;31}, without {@code ESC[} or the final
 * {@code m}. An empty value leaves text unstyled. For {@link StyleRole#PRIMARY_UNDERLINE}, an empty value asks the
 * human renderer to use the current diagnostic's severity role. A human renderer validates every non-empty value and
 * isolates a null value or any character other than an ASCII digit and semicolon as a rendering failure.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=humanPalette :
 * final Palette palette = role -> role == StyleRole.ERROR ? "1;35" : "";
 * return HumanRenderer.builder().color(ColorMode.ALWAYS).palette(palette).build()
 *         .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Supplied palettes are immutable and thread-safe. A custom implementation must be thread-safe when a renderer
 * containing it is shared and must be a pure function of its role for deterministic output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HumanRenderer.Builder#palette(Palette)
 */
@FunctionalInterface
public interface Palette {

    /**
     * Returns SGR parameter text for one semantic role.
     *
     * @param role the role whose styling is requested
     * @return digits and semicolons only, or the empty string for unstyled text
     * @throws NullPointerException if {@code role} is {@code null}
     */
    @NotNull
    String sgr(@NotNull final StyleRole role);

    /**
     * Returns the shared conventional terminal palette.
     *
     * @return the same immutable standard palette on every call
     */
    @NotNull
    @Contract(pure = true)
    static Palette standard() {
        return PaletteSupport.STANDARD;
    }

    /**
     * Returns the shared palette that leaves every role unstyled.
     *
     * @return the same immutable plain palette on every call
     */
    @NotNull
    @Contract(pure = true)
    static Palette plain() {
        return PaletteSupport.PLAIN;
    }
}

/**
 * Keeps supplied palette implementations out of the functional interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PaletteSupport {

    /**
     * Shared immutable conventional palette.
     */
    @NotNull
    static final Palette STANDARD = PaletteSupport::standardSgr;

    /**
     * Shared immutable no-colour palette.
     */
    @NotNull
    static final Palette PLAIN = role -> {
        Objects.requireNonNull(role, "role");
        return "";
    };

    /**
     * Prevents construction of the palette holder.
     */
    private PaletteSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * Selects the conventional SGR parameter for one non-null role.
     *
     * @param role the role to select
     * @return the stable SGR parameter text
     * @throws NullPointerException if {@code role} is {@code null}
     */
    @NotNull
    private static String standardSgr(@NotNull final StyleRole role) {
        Objects.requireNonNull(role, "role");
        return switch (role) {
            case ERROR -> "1;31";
            case WARNING -> "1;33";
            case INFO, HINT -> "1;36";
            case BUG -> "1;35";
            case NOTE -> "1;32";
            case HELP -> "1;36";
            case HEADER_MESSAGE, CODE, SYMBOL, TYPE, KEYWORD -> "1";
            case TITLE -> "36";
            case LINE_NUMBER, GUTTER, SECONDARY_UNDERLINE -> "1;34";
            case ESCAPE -> "7";
            case INSERTION -> "32";
            case DELETION -> "31";
            case PATH, NUMBER, PRIMARY_UNDERLINE -> "";
        };
    }
}
