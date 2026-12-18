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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.Palette;
import de.splatgames.aether.nodes.diagnostic.render.StyleRole;
import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes validated ANSI styling and OSC 8 links into one diagnostic buffer.
 *
 * <p>The mutable writer is confined to the calling render operation. Palette parameter validation prevents a custom
 * palette from injecting arbitrary terminal control. Styling and link wrappers are omitted for empty text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AnsiWriter {

    /**
     * CSI prefix used by Select Graphic Rendition sequences.
     */
    @NotNull
    private static final String CSI = "\u001B[";

    /**
     * OSC 8 prefix used by terminal hyperlinks.
     */
    @NotNull
    private static final String OSC_LINK = "\u001B]8;;";

    /**
     * String terminator used by terminal hyperlinks.
     */
    @NotNull
    private static final String STRING_TERMINATOR = "\u001B\\";

    /**
     * Per-diagnostic destination buffer.
     */
    @NotNull
    private final StringBuilder out;

    /**
     * Semantic-to-SGR mapping.
     */
    @NotNull
    private final Palette palette;

    /**
     * Whether SGR sequences may be emitted.
     */
    private final boolean color;

    /**
     * Whether portable OSC 8 links may be emitted.
     */
    private final boolean hyperlinks;

    /**
     * Creates a writer over a caller-owned diagnostic buffer.
     *
     * @param out the mutable destination
     * @param palette the semantic colour palette
     * @param color whether SGR sequences are enabled
     * @param hyperlinks whether OSC 8 links are enabled
     * @throws NullPointerException if {@code out} or {@code palette} is {@code null}
     */
    public AnsiWriter(@NotNull final StringBuilder out, @NotNull final Palette palette,
                      final boolean color, final boolean hyperlinks) {
        this.out = Objects.requireNonNull(out, "out");
        this.palette = Objects.requireNonNull(palette, "palette");
        this.color = color;
        this.hyperlinks = hyperlinks;
    }

    /**
     * Appends unstyled text verbatim.
     *
     * @param text the text to append
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public void append(@NotNull final CharSequence text) {
        this.out.append(Objects.requireNonNull(text, "text"));
    }

    /**
     * Appends one unstyled character.
     *
     * @param value the character to append
     */
    public void append(final char value) {
        this.out.append(value);
    }

    /**
     * Appends one character repeatedly without allocating an intermediate repeated string.
     *
     * @param value the character to append
     * @param count the non-negative repetition count
     * @throws IllegalArgumentException if {@code count} is negative
     */
    public void repeat(final char value, final int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        for (int index = 0; index < count; index++) {
            this.out.append(value);
        }
    }

    /**
     * Repeats one character using one semantic role without allocating an intermediate repeated string.
     *
     * @param role the semantic style role
     * @param value the character to append
     * @param count the non-negative repetition count
     * @throws NullPointerException if {@code role} or the queried palette result is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative or the palette returns invalid SGR parameter text
     */
    public void styledRepeat(@NotNull final StyleRole role, final char value, final int count) {
        Objects.requireNonNull(role, "role");
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        if (count == 0) {
            return;
        }
        if (!this.color) {
            this.repeat(value, count);
            return;
        }
        final String sgr = this.sgr(role);
        if (sgr.isEmpty()) {
            this.repeat(value, count);
            return;
        }
        this.out.append(CSI).append(sgr).append('m');
        this.repeat(value, count);
        this.out.append(CSI).append("0m");
    }

    /**
     * Appends text using one semantic role when colour is enabled.
     *
     * @param role the semantic style role
     * @param text the text to append
     * @throws NullPointerException if {@code role}, {@code text} or the palette result is {@code null}
     * @throws IllegalArgumentException if the palette returns invalid SGR parameter text
     */
    public void styled(@NotNull final StyleRole role, @NotNull final CharSequence text) {
        this.styled(role, null, text);
    }

    /**
     * Appends text using a fallback role when the primary role maps to an empty SGR parameter.
     *
     * @param role the first semantic style role
     * @param fallback the fallback role, or {@code null} to leave an empty mapping unstyled
     * @param text the text to append
     * @throws NullPointerException if {@code role}, {@code text} or a queried palette result is {@code null}
     * @throws IllegalArgumentException if the palette returns invalid SGR parameter text
     */
    public void styled(@NotNull final StyleRole role, @Nullable final StyleRole fallback,
                       @NotNull final CharSequence text) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(text, "text");
        if (text.isEmpty() || !this.color) {
            this.out.append(text);
            return;
        }
        String sgr = this.sgr(role);
        if (sgr.isEmpty() && fallback != null) {
            sgr = this.sgr(fallback);
        }
        if (sgr.isEmpty()) {
            this.out.append(text);
            return;
        }
        this.out.append(CSI).append(sgr).append('m').append(text).append(CSI).append("0m");
    }

    /**
     * Appends optionally linked text using one semantic style role.
     *
     * <p>A null target, disabled links, a target containing non-ASCII source characters or non-portable ASCII output
     * degrades exactly to {@link #styled(StyleRole, CharSequence)}.
     *
     * @param target the optional link destination
     * @param role the semantic style role
     * @param text the visible text
     * @throws NullPointerException if {@code role} or {@code text} is {@code null}
     * @throws IllegalArgumentException if the palette returns invalid SGR parameter text
     */
    public void link(@Nullable final URI target, @NotNull final StyleRole role,
                     @NotNull final CharSequence text) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(text, "text");
        if (text.isEmpty() || !this.hyperlinks || target == null || !portable(target.toString())) {
            this.styled(role, text);
            return;
        }
        final String ascii = target.toASCIIString();
        if (!portable(ascii)) {
            this.styled(role, text);
            return;
        }
        this.out.append(OSC_LINK).append(ascii).append(STRING_TERMINATOR);
        this.styled(role, text);
        this.out.append(OSC_LINK).append(STRING_TERMINATOR);
    }

    /**
     * Writes one deterministic LF.
     */
    public void newLine() {
        this.out.append('\n');
    }

    /**
     * Queries and validates one palette result.
     *
     * @param role the role being rendered
     * @return valid parameter text, possibly empty
     * @throws NullPointerException if the palette result is {@code null}
     * @throws IllegalArgumentException if it contains anything except digits and semicolons
     */
    @NotNull
    private String sgr(@NotNull final StyleRole role) {
        final String value = this.palette.sgr(role);
        if (value == null) {
            throw new NullPointerException("palette returned null for " + role);
        }
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if ((character < '0' || character > '9') && character != ';') {
                throw new IllegalArgumentException("palette returned invalid SGR for " + role + ": " + value);
            }
        }
        return value;
    }

    /**
     * Reports whether text contains only portable OSC 8 bytes.
     *
     * @param value the URI spelling to inspect
     * @return {@code true} when every character lies in ASCII 32 through 126
     */
    private static boolean portable(@NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < 0x20 || character > 0x7E) {
                return false;
            }
        }
        return true;
    }
}
