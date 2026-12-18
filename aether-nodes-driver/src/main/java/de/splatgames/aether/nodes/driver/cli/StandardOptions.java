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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.driver.report.DiagnosticFormat;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Declares the standard option keys understood by compiler drivers.
 *
 * <p>Every constant is an immutable identity key. Consumers extend {@link #ALL} by adding these same instances through
 * {@link OptionSet.Builder#addAll(OptionSet)}; redeclaring a spelling creates a different identity and is rejected when
 * both keys enter one set. The declarations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OptionSet#standard()
 */
public final class StandardOptions {

    /**
     * Writes outputs below {@code out} by default and never contributes its path to action keys.
     */
    @NotNull
    public static final OptionKey<Path> OUTPUT = OptionKey.value("--output", ValueParser.path())
            .alias("-o")
            .metavar("path")
            .help("write outputs below <path>")
            .defaultValue(Path.of("out"))
            .tracking(Tracking.UNTRACKED)
            .group("Output")
            .build();

    /**
     * Selects human diagnostics by default and never contributes presentation to action keys.
     */
    @NotNull
    public static final OptionKey<DiagnosticFormat> DIAGNOSTIC_FORMAT =
            OptionKey.value("--diagnostic-format", ValueParser.choice(DiagnosticFormat.class))
                    .alias("--message-format")
                    .metavar("format")
                    .help("diagnostic format: human, short, raw, json or sarif")
                    .defaultValue(DiagnosticFormat.HUMAN)
                    .tracking(Tracking.UNTRACKED)
                    .group("Diagnostics")
                    .build();

    /**
     * Selects an optional diagnostics destination without contributing its path to action keys.
     */
    @NotNull
    public static final OptionKey<Path> DIAGNOSTICS_OUTPUT =
            OptionKey.value("--diagnostics-output", ValueParser.path())
                    .metavar("path")
                    .help("write diagnostics to <path> instead of standard error")
                    .tracking(Tracking.UNTRACKED)
                    .group("Diagnostics")
                    .build();

    /**
     * Selects automatic diagnostic colouring by default without changing action keys.
     */
    @NotNull
    public static final OptionKey<ColorMode> COLOR = OptionKey.value("--color", ValueParser.choice(ColorMode.class))
            .metavar("when")
            .help("colour diagnostics: auto, always or never")
            .defaultValue(ColorMode.AUTO)
            .tracking(Tracking.UNTRACKED)
            .group("Diagnostics")
            .build();

    /**
     * Limits shown errors to 100 by default and tracks the diagnostic-only choice.
     */
    @NotNull
    public static final OptionKey<Integer> ERROR_LIMIT = OptionKey.value(
                    "--error-limit", ValueParser.integer(0, 1_000_000))
            .metavar("count")
            .help("stop showing errors after <count>; 0 shows all")
            .defaultValue(100)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .visibility(HelpVisibility.ADVANCED)
            .group("Diagnostics")
            .build();

    /**
     * Limits shown warnings to 100 by default and tracks the diagnostic-only choice.
     */
    @NotNull
    public static final OptionKey<Integer> WARNING_LIMIT = OptionKey.value(
                    "--warning-limit", ValueParser.integer(0, 1_000_000))
            .metavar("count")
            .help("stop showing warnings after <count>; 0 shows all")
            .defaultValue(100)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .visibility(HelpVisibility.ADVANCED)
            .group("Diagnostics")
            .build();

    /**
     * Enables warnings-as-errors and contributes only to diagnostic action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> WERROR = OptionKey.flag("--werror")
            .help("report warnings as errors")
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .group("Diagnostics")
            .build();

    /**
     * Appends {@code -W} or {@code --warn} lint controls in encounter order.
     */
    @NotNull
    public static final OptionKey<String> WARN = OptionKey.value("--warn", ValueParser.string())
            .adjacentShort('W')
            .metavar("lint")
            .help("report <lint> as a warning")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .group("Diagnostics")
            .build();

    /**
     * Appends {@code -A} or {@code --allow} lint controls in encounter order.
     */
    @NotNull
    public static final OptionKey<String> ALLOW = OptionKey.value("--allow", ValueParser.string())
            .adjacentShort('A')
            .metavar("lint")
            .help("do not report <lint>")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .group("Diagnostics")
            .build();

    /**
     * Appends {@code -D} or {@code --deny} lint controls in encounter order.
     */
    @NotNull
    public static final OptionKey<String> DENY = OptionKey.value("--deny", ValueParser.string())
            .adjacentShort('D')
            .metavar("lint")
            .help("report <lint> as an error")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .group("Diagnostics")
            .build();

    /**
     * Appends advanced {@code -F} or {@code --forbid} lint controls in encounter order.
     */
    @NotNull
    public static final OptionKey<String> FORBID = OptionKey.value("--forbid", ValueParser.string())
            .adjacentShort('F')
            .metavar("lint")
            .help("report <lint> as an error that later options cannot lower")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .visibility(HelpVisibility.ADVANCED)
            .group("Diagnostics")
            .build();

    /**
     * Selects an advanced cache directory without contributing its path to action keys.
     */
    @NotNull
    public static final OptionKey<Path> CACHE_DIR = OptionKey.value("--cache-dir", ValueParser.path())
            .metavar("path")
            .help("keep the build cache in <path>")
            .tracking(Tracking.UNTRACKED)
            .visibility(HelpVisibility.ADVANCED)
            .group("Build")
            .build();

    /**
     * Disables cache reads and writes without changing action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> NO_CACHE = OptionKey.flag("--no-cache")
            .help("do not read or write the build cache")
            .tracking(Tracking.UNTRACKED)
            .group("Build")
            .build();

    /**
     * Selects one through 4,096 parallel jobs without embedding machine-dependent defaults in the key.
     */
    @NotNull
    public static final OptionKey<Integer> JOBS = OptionKey.value("--jobs", ValueParser.integer(1, 4096))
            .alias("-j")
            .metavar("count")
            .help("run up to <count> jobs in parallel (default: number of processors)")
            .tracking(Tracking.UNTRACKED)
            .group("Build")
            .build();

    /**
     * Appends output-affecting input inclusion patterns.
     */
    @NotNull
    public static final OptionKey<String> INCLUDE = OptionKey.value("--include", ValueParser.string())
            .metavar("glob")
            .help("compile only inputs matching <glob>")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Build")
            .build();

    /**
     * Appends output-affecting input exclusion patterns.
     */
    @NotNull
    public static final OptionKey<String> EXCLUDE = OptionKey.value("--exclude", ValueParser.string())
            .metavar("glob")
            .help("skip inputs matching <glob>")
            .repetition(Repetition.APPEND)
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Build")
            .build();

    /**
     * Requests rebuilding when inputs change without contributing the mode to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> WATCH = OptionKey.flag("--watch")
            .help("rebuild whenever an input changes")
            .tracking(Tracking.UNTRACKED)
            .group("Build")
            .build();

    /**
     * Requests advanced build-plan output without contributing presentation to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> PRINT_PLAN = OptionKey.flag("--print-plan")
            .help("print the build plan instead of building")
            .tracking(Tracking.UNTRACKED)
            .visibility(HelpVisibility.ADVANCED)
            .group("Build")
            .build();

    /**
     * Requests advanced cache-key explanations without changing action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> EXPLAIN_CACHE = OptionKey.flag("--explain-cache")
            .help("print the cache key of every unit")
            .tracking(Tracking.UNTRACKED)
            .visibility(HelpVisibility.ADVANCED)
            .group("Build")
            .build();

    /**
     * Requests advanced cache verification without changing action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> VERIFY_CACHE = OptionKey.flag("--verify-cache")
            .help("recompile cached units and compare the results")
            .tracking(Tracking.UNTRACKED)
            .visibility(HelpVisibility.ADVANCED)
            .group("Build")
            .build();

    /**
     * Requests advanced phase timings without contributing presentation to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> TIMINGS = OptionKey.flag("--timings")
            .help("report the time spent in each phase")
            .tracking(Tracking.UNTRACKED)
            .visibility(HelpVisibility.ADVANCED)
            .group("Build")
            .build();

    /**
     * Requests recompilation of every unit without changing action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> CLEAN = OptionKey.flag("--clean")
            .help("compile every unit again without reading the build cache")
            .tracking(Tracking.UNTRACKED)
            .group("Build")
            .build();

    /**
     * Requests a diagnostic-code explanation without contributing the request to action keys.
     */
    @NotNull
    public static final OptionKey<String> EXPLAIN = OptionKey.value("--explain", ValueParser.string())
            .metavar("code")
            .help("print the explanation of a diagnostic code")
            .tracking(Tracking.UNTRACKED)
            .group("Information")
            .build();

    /**
     * Requests standard help without contributing presentation to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> HELP = OptionKey.flag("--help")
            .alias("-h")
            .help("print this help")
            .tracking(Tracking.UNTRACKED)
            .group("Information")
            .build();

    /**
     * Requests help including advanced options without contributing presentation to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> HELP_ADVANCED = OptionKey.flag("--help-advanced")
            .help("print help including advanced options")
            .tracking(Tracking.UNTRACKED)
            .group("Information")
            .build();

    /**
     * Requests compiler version output without contributing presentation to action keys.
     */
    @NotNull
    public static final OptionKey<Boolean> VERSION = OptionKey.flag("--version")
            .help("print the compiler version")
            .tracking(Tracking.UNTRACKED)
            .group("Information")
            .build();

    /**
     * Contains all standard keys in help order and rejects watch mode combined with plan printing.
     */
    @NotNull
    public static final OptionSet ALL = OptionSet.builder()
            .add(OUTPUT)
            .add(DIAGNOSTIC_FORMAT)
            .add(DIAGNOSTICS_OUTPUT)
            .add(COLOR)
            .add(ERROR_LIMIT)
            .add(WARNING_LIMIT)
            .add(WERROR)
            .add(WARN)
            .add(ALLOW)
            .add(DENY)
            .add(FORBID)
            .add(CACHE_DIR)
            .add(NO_CACHE)
            .add(JOBS)
            .add(INCLUDE)
            .add(EXCLUDE)
            .add(WATCH)
            .add(PRINT_PLAN)
            .add(EXPLAIN_CACHE)
            .add(VERIFY_CACHE)
            .add(TIMINGS)
            .add(CLEAN)
            .add(EXPLAIN)
            .add(HELP)
            .add(HELP_ADVANCED)
            .add(VERSION)
            .conflicts(WATCH, PRINT_PLAN)
            .build();

    /**
     * Prevents construction of the constants holder.
     */
    private StandardOptions() {
    }
}
