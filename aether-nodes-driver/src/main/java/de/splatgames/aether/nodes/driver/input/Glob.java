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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.driver.input.GlobCompiler.Segment;
import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Matches a bounded portable glob against normalized root-relative paths.
 *
 * <h2>Grammar</h2>
 * Patterns are anchored at the root. A star matches any run within one segment, a question mark matches one Unicode
 * code point, and a character class matches one code point or inclusive range. A segment that is exactly {@code **}
 * matches zero or more complete segments; inside a longer segment consecutive stars have ordinary star semantics.
 * Backslash escapes the next code point except slash. Braces provide ordered alternatives and may span segments.
 * Character classes support {@code !} or {@code ^} negation and backslash escapes.
 *
 * <p>Compilation accepts at most {@value #MAX_PATTERN_LENGTH} UTF-16 units, {@value #MAX_BRACE_DEPTH} nested braces,
 * and {@value #MAX_ALTERNATIVES} expanded alternatives. Empty patterns, malformed escapes, braces or classes, reversed
 * ranges, absolute alternatives, and empty, {@code .}, or {@code ..} segments produce {@code AN0822}; pattern text
 * never causes an exception. Matching requires a canonical portable relative path and returns {@code false} for invalid
 * path text.
 *
 * <h2>Matching</h2>
 * Matching is by Unicode code point. Case-insensitive matching applies simple case folding to literals and considers
 * lower, upper, and title case variants for classes. Unless dotfile matching is enabled, wildcard elements cannot match
 * the dot that starts a segment, while an explicit or escaped dot can.
 *
 * <h2>Performance and thread safety</h2>
 * Values are immutable and thread-safe. Segment matching is iterative. Whole-segment matching uses memory proportional
 * to the path segment count and work proportional to pattern segments times path segments; ordinary stars retain one
 * bounded backtrack point.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=compileGlob :
 * final GlobResult result = Glob.compile(pattern, GlobOptions.defaults());
 * if (result.isValid()) {
 *     return Boolean.toString(result.glob().matches("src/a/Main.calc"));
 * }
 * return result.problem().message().toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GlobOptions
 * @see GlobResult
 */
public final class Glob {

    /**
     * Maximum pattern length in UTF-16 units.
     */
    public static final int MAX_PATTERN_LENGTH = 4_096;

    /**
     * Maximum brace nesting depth.
     */
    public static final int MAX_BRACE_DEPTH = 8;

    /**
     * Maximum number of materialized brace alternatives.
     */
    public static final int MAX_ALTERNATIVES = 1_024;

    /**
     * Original pattern text retained for diagnostics and value identity.
     */
    @NotNull
    private final String pattern;

    /**
     * Matching options retained for value identity.
     */
    @NotNull
    private final GlobOptions options;

    /**
     * Parsed alternatives in expansion order.
     */
    @NotNull
    private final List<List<Segment>> alternatives;

    /**
     * Stores a successful bounded compilation.
     *
     * @param pattern original pattern
     * @param options matching options
     * @param alternatives parsed alternatives
     */
    private Glob(@NotNull final String pattern,
            @NotNull final GlobOptions options,
            @NotNull final List<List<Segment>> alternatives) {
        this.pattern = pattern;
        this.options = options;
        this.alternatives = alternatives;
    }

    /**
     * Compiles a pattern with the standard matching options.
     *
     * @param pattern anchored portable pattern
     * @return a compiled glob or an {@code AN0822} diagnostic
     * @throws NullPointerException if {@code pattern} is {@code null}
     */
    @NotNull
    public static GlobResult compile(@NotNull final String pattern) {
        return compile(pattern, GlobOptions.defaults());
    }

    /**
     * Compiles a pattern without throwing for malformed pattern text.
     *
     * @param pattern anchored portable pattern
     * @param options matching options
     * @return a compiled glob or an {@code AN0822} diagnostic
     * @throws NullPointerException if {@code pattern} or {@code options} is {@code null}
     */
    @NotNull
    public static GlobResult compile(@NotNull final String pattern,
            @NotNull final GlobOptions options) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(options, "options");
        final GlobCompiler.Compilation compilation = GlobCompiler.compile(pattern);
        if (compilation.reason() != null) {
            return new GlobResult(null, InputDiagnostics.invalidGlob(pattern, compilation.reason()));
        }
        return new GlobResult(new Glob(
                pattern,
                options,
                Objects.requireNonNull(compilation.alternatives(), "alternatives")), null);
    }

    /**
     * Matches a complete canonical root-relative path.
     *
     * @param relativePath portable path using forward slashes
     * @return {@code false} for invalid path text; otherwise whether an alternative matches the complete path
     * @throws NullPointerException if {@code relativePath} is {@code null}
     */
    @Contract(pure = true)
    public boolean matches(@NotNull final String relativePath) {
        Objects.requireNonNull(relativePath, "relativePath");
        if (RelativePathRule.violation(relativePath) != null) {
            return false;
        }
        return this.matchesUnchecked(relativePath);
    }

    /**
     * Matches scanner-discovered path text before portable-name validation.
     *
     * <p>The scanner needs wildcard selection to precede reporting a host file name that the portable path grammar
     * rejects. Callers must use {@link #matches(String)}.
     *
     * @param relativePath non-empty root-relative path text using the host entry names
     * @return whether an alternative matches the complete path
     */
    boolean matchesUnchecked(@NotNull final String relativePath) {
        return GlobMatcher.matches(this.alternatives, relativePath, this.options);
    }

    /**
     * Returns the exact source pattern.
     *
     * @return the bounded original pattern text
     */
    @NotNull
    @Contract(pure = true)
    public String pattern() {
        return this.pattern;
    }

    /**
     * Returns the immutable matching options.
     *
     * @return options used by {@link #matches(String)}
     */
    @NotNull
    @Contract(pure = true)
    public GlobOptions options() {
        return this.options;
    }

    /**
     * Compares source pattern and matching options.
     *
     * @param other candidate value
     * @return whether both value components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof Glob glob
                && this.pattern.equals(glob.pattern)
                && this.options.equals(glob.options));
    }

    /**
     * Hashes source pattern and matching options.
     *
     * @return deterministic value hash
     */
    @Override
    public int hashCode() {
        return 31 * this.pattern.hashCode() + this.options.hashCode();
    }

    /**
     * Returns the bounded original pattern.
     *
     * @return the same text as {@link #pattern()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.pattern;
    }
}
