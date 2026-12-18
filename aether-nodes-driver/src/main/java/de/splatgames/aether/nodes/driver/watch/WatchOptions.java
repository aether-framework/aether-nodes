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

package de.splatgames.aether.nodes.driver.watch;

import de.splatgames.aether.nodes.driver.input.Glob;
import de.splatgames.aether.nodes.driver.input.GlobOptions;
import de.splatgames.aether.nodes.driver.input.GlobResult;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Configures debounce, polling fallback, ignored file names, and the change source used by watch mode.
 *
 * <p>Defaults debounce relevant hints for 50 milliseconds and poll every 2 seconds after a platform-watch failure.
 * Editor backup, swap, and safe-write names are ignored by default. Ignore patterns use portable root-relative paths,
 * are anchored at each directory operand, and match dotfiles. They affect watch hints only and never change which files
 * a compiler build selects. Explicit file operands are never ignored.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=watchOptions :
 * final WatchOptions watch = WatchOptions.defaults()
 *         .withDebounce(Duration.ofMillis(100))
 *         .withIgnored(List.of("**" + "/*~", "**" + "/generated/**"));
 * final CompilerDriver driver = CompilerDriver.builder(identity)
 *         .sources(InputScanner.extensions(".calc"))
 *         .compiler(DriverSnippets::compile, null)
 *         .watchOptions(watch)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <p>To extend the default ignore list, copy the pattern texts returned by {@link Glob#pattern()} and append new texts
 * before calling {@link #withIgnored(List)}; that method replaces rather than merges the list.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. A configured {@link ChangeSource.Factory} can be called concurrently when one
 * compiler driver serves independent runs and must synchronize mutable factory state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.driver.CompilerDriver.Builder#watchOptions(WatchOptions)
 */
public final class WatchOptions {

    /**
     * Minimum polling interval accepted by platform fallback and polling sources.
     */
    @NotNull
    private static final Duration MIN_POLL_INTERVAL = Duration.ofMillis(1);

    /**
     * Maximum polling interval accepted by platform fallback and polling sources.
     */
    @NotNull
    private static final Duration MAX_POLL_INTERVAL = Duration.ofHours(1);

    /**
     * Maximum debounce interval accepted by watch mode.
     */
    @NotNull
    private static final Duration MAX_DEBOUNCE = Duration.ofSeconds(60);

    /**
     * Matching options that include leading-dot editor files.
     */
    @NotNull
    private static final GlobOptions IGNORE_GLOB_OPTIONS = new GlobOptions(false, true);

    /**
     * Default ignored pattern texts in stable match order.
     */
    @NotNull
    private static final List<String> DEFAULT_IGNORE_PATTERNS = List.of(
            "**/*~",
            "**/.#*",
            "**/#*#",
            "**/*.sw[a-px]",
            "**/4913",
            "**/*___jb_tmp___",
            "**/*___jb_old___");

    /**
     * Shared immutable default options.
     */
    @NotNull
    private static final WatchOptions DEFAULTS = new WatchOptions(
            Duration.ofMillis(50),
            Duration.ofSeconds(2),
            compileIgnored(DEFAULT_IGNORE_PATTERNS),
            null);

    /**
     * Quiet period between the last hint and a content rescan.
     */
    @NotNull
    private final Duration debounce;

    /**
     * Interval used only by the automatic polling fallback.
     */
    @NotNull
    private final Duration pollInterval;

    /**
     * Compiled root-relative ignored patterns in caller order.
     */
    @NotNull
    private final List<Glob> ignored;

    /**
     * Optional custom source factory; null selects the platform source.
     */
    @Nullable
    private final ChangeSource.Factory changeSource;

    /**
     * Stores one validated immutable configuration.
     *
     * @param debounce quiet period between hints and a rescan
     * @param pollInterval automatic polling fallback interval
     * @param ignored compiled ignore patterns
     * @param changeSource custom source factory, or {@code null} for the platform source
     */
    private WatchOptions(@NotNull final Duration debounce,
            @NotNull final Duration pollInterval,
            @NotNull final List<Glob> ignored,
            @Nullable final ChangeSource.Factory changeSource) {
        this.debounce = debounce;
        this.pollInterval = pollInterval;
        this.ignored = ignored;
        this.changeSource = changeSource;
    }

    /**
     * Returns the shared standard watch configuration.
     *
     * @return debounce 50 milliseconds, polling fallback 2 seconds, seven editor-file ignores, and platform watching
     */
    @NotNull
    @Contract(pure = true)
    public static WatchOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with a different quiet period between the last hint and a rescan.
     *
     * <p>Zero requests a rescan as soon as a poll returns no further changes. A continuing burst is still settled after
     * an internal finite limit derived from this duration.
     *
     * @param debounce duration from zero through 60 seconds inclusive
     * @return new configuration with the requested duration
     * @throws NullPointerException if {@code debounce} is {@code null}
     * @throws IllegalArgumentException if {@code debounce} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public WatchOptions withDebounce(@NotNull final Duration debounce) {
        Objects.requireNonNull(debounce, "debounce");
        if (debounce.isNegative() || debounce.compareTo(MAX_DEBOUNCE) > 0) {
            throw new IllegalArgumentException("debounce must be between 0 and 60 s: " + debounce);
        }
        return new WatchOptions(debounce, this.pollInterval, this.ignored, this.changeSource);
    }

    /**
     * Returns a copy with a different interval for automatic polling fallback.
     *
     * <p>A custom change-source factory decides its own timing; this interval is used only when opening or registering
     * the platform source fails.
     *
     * @param interval duration from one millisecond through one hour inclusive
     * @return new configuration with the requested interval
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public WatchOptions withPollInterval(@NotNull final Duration interval) {
        requirePollingInterval(interval);
        return new WatchOptions(this.debounce, interval, this.ignored, this.changeSource);
    }

    /**
     * Returns a copy whose complete watch-ignore list is compiled from the supplied patterns.
     *
     * <p>Patterns are matched in list order against portable root-relative paths with wildcard dotfile matching
     * enabled. An empty list ignores nothing. The incoming list is copied.
     *
     * @param patterns complete replacement list of portable glob patterns
     * @return new configuration with compiled immutable patterns
     * @throws NullPointerException if {@code patterns} or one of its elements is {@code null}
     * @throws IllegalArgumentException if a pattern is invalid
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public WatchOptions withIgnored(@NotNull final List<String> patterns) {
        Objects.requireNonNull(patterns, "patterns");
        return new WatchOptions(this.debounce, this.pollInterval, compileIgnored(patterns), this.changeSource);
    }

    /**
     * Returns a copy that opens change sources through the supplied factory.
     *
     * @param factory factory called once for each watch session
     * @return new configuration using the custom source
     * @throws NullPointerException if {@code factory} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public WatchOptions withChangeSource(@NotNull final ChangeSource.Factory factory) {
        Objects.requireNonNull(factory, "factory");
        return new WatchOptions(this.debounce, this.pollInterval, this.ignored, factory);
    }

    /**
     * Returns the quiet period between the last relevant hint and a content rescan.
     *
     * @return duration from zero through 60 seconds inclusive
     */
    @NotNull
    @Contract(pure = true)
    public Duration debounce() {
        return this.debounce;
    }

    /**
     * Returns the interval used by automatic polling fallback.
     *
     * @return duration from one millisecond through one hour inclusive
     */
    @NotNull
    @Contract(pure = true)
    public Duration pollInterval() {
        return this.pollInterval;
    }

    /**
     * Returns the compiled ignore patterns in configured order.
     *
     * @return immutable replacement list matched against directory-root-relative paths
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Glob> ignored() {
        return this.ignored;
    }

    /**
     * Returns the custom source factory when one is configured.
     *
     * @return custom factory, or {@code null} to use platform watching with polling fallback
     */
    @Nullable
    @Contract(pure = true)
    public ChangeSource.Factory changeSource() {
        return this.changeSource;
    }

    /**
     * Returns a bounded summary that does not invoke the configured factory.
     *
     * @return debounce, fallback interval, ignored-pattern count, and source selection
     */
    @NotNull
    @Override
    public String toString() {
        return "WatchOptions[debounce=" + this.debounce
                + ", pollInterval=" + this.pollInterval
                + ", ignored=" + this.ignored.size()
                + ", changeSource=" + (this.changeSource == null ? "platform" : "custom") + ']';
    }

    /**
     * Compiles caller patterns with dotfile matching while preserving their order.
     *
     * @param patterns non-null pattern collection
     * @return immutable compiled patterns
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if a pattern is invalid
     */
    @NotNull
    private static List<Glob> compileIgnored(@NotNull final List<String> patterns) {
        final List<Glob> compiled = new ArrayList<>(patterns.size());
        for (final String pattern : patterns) {
            Objects.requireNonNull(pattern, "pattern");
            final GlobResult result = Glob.compile(pattern, IGNORE_GLOB_OPTIONS);
            if (!result.isValid()) {
                throw new IllegalArgumentException("invalid ignore pattern " + pattern + ": "
                        + Objects.requireNonNull(result.problem(), "problem").message().toPlainString());
            }
            compiled.add(Objects.requireNonNull(result.glob(), "glob"));
        }
        return List.copyOf(compiled);
    }

    /**
     * Validates a polling interval shared by options and polling sources.
     *
     * @param interval candidate interval
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is outside the supported range
     */
    static void requirePollingInterval(@NotNull final Duration interval) {
        Objects.requireNonNull(interval, "interval");
        if (interval.compareTo(MIN_POLL_INTERVAL) < 0 || interval.compareTo(MAX_POLL_INTERVAL) > 0) {
            throw new IllegalArgumentException("polling interval must be between 1 ms and 1 h: " + interval);
        }
    }
}
