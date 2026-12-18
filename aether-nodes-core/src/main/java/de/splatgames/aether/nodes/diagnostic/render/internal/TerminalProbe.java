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

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import java.io.Console;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Applies the environment and charset probes used by terminal-oriented renderer factories.
 *
 * <p>The JDK exposes no terminal query for stderr. {@link #isTerminal()} therefore uses the process console, which
 * reflects stdin and stdout, as a documented approximation. Legacy Windows consoles without virtual-terminal mode
 * are not claimed to support ANSI sequences. All environment-dependent rules also have parameterized methods so tests
 * do not depend on the process running the build.
 *
 * <p>The type is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TerminalProbe {

    /**
     * Every non-ASCII glyph that Unicode human rendering can introduce.
     */
    @NotNull
    public static final String UNICODE_GLYPHS = "│╭▸├━─╰╴┏┃┗…␀␡◌";

    /**
     * Prevents construction of the stateless probe.
     */
    private TerminalProbe() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether automatic ANSI colour is allowed for injected process state.
     *
     * <p>A non-empty {@code NO_COLOR}, a non-terminal process or the exact terminal name {@code dumb} disables colour.
     * A missing entry and a null map value are treated as absent.
     *
     * @param environment the process environment view
     * @param terminal whether output is believed to reach a terminal
     * @return {@code true} when automatic colour may be emitted
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    public static boolean colorAllowed(@NotNull final Map<String, String> environment, final boolean terminal) {
        Objects.requireNonNull(environment, "environment");
        final String noColor = environment.get("NO_COLOR");
        return terminal && (noColor == null || noColor.isEmpty()) && !"dumb".equals(environment.get("TERM"));
    }

    /**
     * Uses the process console as the JDK's closest approximation of terminal-backed stderr.
     *
     * @return {@code true} when a console exists and identifies itself as terminal-backed
     */
    public static boolean isTerminal() {
        final Console console = System.console();
        return console != null && console.isTerminal();
    }

    /**
     * Selects Unicode only when the named charset encodes every renderer-owned Unicode glyph.
     *
     * <p>A null, malformed or unsupported name falls back to US-ASCII. A fresh encoder is used because charset
     * encoders are mutable and not thread-safe.
     *
     * @param charsetName the candidate charset name, or {@code null}
     * @return {@link GlyphSet#UNICODE} when every probe glyph is encodable; otherwise {@link GlyphSet#ASCII}
     */
    @NotNull
    public static GlyphSet glyphsFor(@Nullable final String charsetName) {
        Charset charset = StandardCharsets.US_ASCII;
        if (charsetName != null) {
            try {
                charset = Charset.forName(charsetName);
            } catch (final IllegalCharsetNameException | UnsupportedCharsetException ignored) {
                charset = StandardCharsets.US_ASCII;
            }
        }
        return charset.newEncoder().canEncode(UNICODE_GLYPHS) ? GlyphSet.UNICODE : GlyphSet.ASCII;
    }

    /**
     * Returns the JDK stderr charset property with deterministic fallbacks.
     *
     * @return {@code stderr.encoding}, then {@code native.encoding}, then {@code US-ASCII}
     */
    @NotNull
    public static String stderrCharsetName() {
        final String stderr = System.getProperty("stderr.encoding");
        if (stderr != null) {
            return stderr;
        }
        final String nativeEncoding = System.getProperty("native.encoding");
        return nativeEncoding == null ? StandardCharsets.US_ASCII.name() : nativeEncoding;
    }

    /**
     * Reads an injected {@code COLUMNS} value in the supported renderer-width range.
     *
     * @param environment the process environment view
     * @param fallback the value returned for absent, malformed or out-of-range input
     * @return a parsed value in {@code [40, 1000]}, or {@code fallback}
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    public static int columns(@NotNull final Map<String, String> environment, final int fallback) {
        Objects.requireNonNull(environment, "environment");
        final String value = environment.get("COLUMNS");
        if (value == null || value.isEmpty() || value.charAt(0) == '+') {
            return fallback;
        }
        try {
            final int parsed = Integer.parseInt(value);
            return parsed >= 40 && parsed <= 1000 ? parsed : fallback;
        } catch (final NumberFormatException ignored) {
            return fallback;
        }
    }

    /**
     * Copies the current process environment for one factory or render call.
     *
     * <p>The operating-system map contains no null keys or values on supported platforms. If that invariant is
     * violated, the empty map preserves deterministic fallback behaviour.
     *
     * @return an unmodifiable snapshot, or the empty map when copying encounters a null entry
     */
    @NotNull
    public static @Unmodifiable Map<String, String> environment() {
        try {
            return Map.copyOf(System.getenv());
        } catch (final NullPointerException ignored) {
            return Map.of();
        }
    }
}
