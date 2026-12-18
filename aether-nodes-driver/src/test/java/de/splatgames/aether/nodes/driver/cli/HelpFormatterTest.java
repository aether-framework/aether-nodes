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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact grouped help layout, visibility, wrapping, and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HelpFormatterTest {

    @Test
    @DisplayName("standard help at width 80 has the pinned layout")
    void formatsStandardHelp() throws IOException {
        final StringBuilder output = new StringBuilder();
        StandardOptions.ALL.formatHelp(output, "aetherc", HelpVisibility.STANDARD, 80);
        assertThat(output.toString()).isEqualTo("""
                Usage: aetherc [options] [inputs...]

                Output:
                  -o, --output <path>       write outputs below <path> (default: out)

                Diagnostics:
                  --diagnostic-format, --message-format <format>
                                            diagnostic format: human, short, raw, json or sarif
                                            (default: human)
                  --diagnostics-output <path>
                                            write diagnostics to <path> instead of standard
                                            error
                  --color <when>            colour diagnostics: auto, always or never (default:
                                            auto)
                  --werror                  report warnings as errors
                  -W, --warn <lint>         report <lint> as a warning
                  -A, --allow <lint>        do not report <lint>
                  -D, --deny <lint>         report <lint> as an error

                Build:
                  --no-cache                do not read or write the build cache
                  -j, --jobs <count>        run up to <count> jobs in parallel (default: number
                                            of processors)
                  --include <glob>          compile only inputs matching <glob>
                  --exclude <glob>          skip inputs matching <glob>
                  --watch                   rebuild whenever an input changes
                  --clean                   compile every unit again without reading the build
                                            cache

                Information:
                  --explain <code>          print the explanation of a diagnostic code
                  -h, --help                print this help
                  --help-advanced           print help including advanced options
                  --version                 print the compiler version
                """);
    }

    @Test
    @DisplayName("advanced help at width 80 includes advanced declarations in insertion order")
    void formatsAdvancedHelp() throws IOException {
        final StringBuilder output = new StringBuilder();
        StandardOptions.ALL.formatHelp(output, "aetherc", HelpVisibility.ADVANCED, 80);
        assertThat(output.toString()).isEqualTo("""
                Usage: aetherc [options] [inputs...]

                Output:
                  -o, --output <path>       write outputs below <path> (default: out)

                Diagnostics:
                  --diagnostic-format, --message-format <format>
                                            diagnostic format: human, short, raw, json or sarif
                                            (default: human)
                  --diagnostics-output <path>
                                            write diagnostics to <path> instead of standard
                                            error
                  --color <when>            colour diagnostics: auto, always or never (default:
                                            auto)
                  --error-limit <count>     stop showing errors after <count>; 0 shows all
                                            (default: 100)
                  --warning-limit <count>   stop showing warnings after <count>; 0 shows all
                                            (default: 100)
                  --werror                  report warnings as errors
                  -W, --warn <lint>         report <lint> as a warning
                  -A, --allow <lint>        do not report <lint>
                  -D, --deny <lint>         report <lint> as an error
                  -F, --forbid <lint>       report <lint> as an error that later options cannot
                                            lower

                Build:
                  --cache-dir <path>        keep the build cache in <path>
                  --no-cache                do not read or write the build cache
                  -j, --jobs <count>        run up to <count> jobs in parallel (default: number
                                            of processors)
                  --include <glob>          compile only inputs matching <glob>
                  --exclude <glob>          skip inputs matching <glob>
                  --watch                   rebuild whenever an input changes
                  --print-plan              print the build plan instead of building
                  --explain-cache           print the cache key of every unit
                  --verify-cache            recompile cached units and compare the results
                  --timings                 report the time spent in each phase
                  --clean                   compile every unit again without reading the build
                                            cache

                Information:
                  --explain <code>          print the explanation of a diagnostic code
                  -h, --help                print this help
                  --help-advanced           print help including advanced options
                  --version                 print the compiler version
                """);
    }

    @Test
    @DisplayName("group order follows the first declared key even when it is hidden")
    void preservesGroupOrderAcrossVisibilityLevels() throws IOException {
        final OptionKey<Boolean> hiddenFirst = OptionKey.flag("--hidden-first")
                .group("Alpha").visibility(HelpVisibility.HIDDEN).build();
        final OptionKey<Boolean> beta = OptionKey.flag("--beta").group("Beta").build();
        final OptionKey<Boolean> alpha = OptionKey.flag("--alpha").group("Alpha").build();
        final OptionSet set = OptionSet.builder().add(hiddenFirst).add(beta).add(alpha).build();
        final StringBuilder output = new StringBuilder();

        set.formatHelp(output, "p", HelpVisibility.STANDARD, 80);
        assertThat(output.toString()).isEqualTo("""
                Usage: p [options] [inputs...]

                Alpha:
                  --alpha

                Beta:
                  --beta
                """);
    }

    @Test
    @DisplayName("a 26-column synopsis stays inline while a 27-column synopsis moves below")
    void appliesSynopsisBoundary() throws IOException {
        final OptionKey<Boolean> inline = OptionKey.flag("--" + "a".repeat(22))
                .help("inline").group("Boundary").build();
        final OptionKey<Boolean> below = OptionKey.flag("--" + "b".repeat(23))
                .help("below").group("Boundary").build();
        final OptionSet set = OptionSet.builder().add(inline).add(below).build();
        final StringBuilder output = new StringBuilder();

        set.formatHelp(output, "p", HelpVisibility.STANDARD, 40);
        assertThat(output.toString()).isEqualTo("""
                Usage: p [options] [inputs...]

                Boundary:
                  --aaaaaaaaaaaaaaaaaaaaaa  inline
                  --bbbbbbbbbbbbbbbbbbbbbbb
                                            below
                """);
    }

    @Test
    @DisplayName("narrow help wraps on spaces and leaves an oversized word unbroken")
    void wrapsNarrowDescriptions() throws IOException {
        final OptionKey<Boolean> words = OptionKey.flag("--x")
                .help("one two three four five").group("Narrow").build();
        final OptionKey<Boolean> longWord = OptionKey.flag("--long")
                .help("x".repeat(60)).group("Narrow").build();
        final OptionSet set = OptionSet.builder().add(words).add(longWord).build();
        final StringBuilder output = new StringBuilder();

        set.formatHelp(output, "p", HelpVisibility.STANDARD, 40);
        assertThat(output.toString()).isEqualTo("""
                Usage: p [options] [inputs...]

                Narrow:
                  --x                       one two
                                            three four
                                            five
                  --long
                                            xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx
                """);
    }

    @Test
    @DisplayName("hidden options appear only at hidden visibility")
    void filtersHiddenOptions() throws IOException {
        final OptionKey<Boolean> visible = OptionKey.flag("--visible").build();
        final OptionKey<Boolean> hidden = OptionKey.flag("--secret")
                .visibility(HelpVisibility.HIDDEN).build();
        final OptionSet set = OptionSet.builder().add(visible).add(hidden).build();
        final StringBuilder standard = new StringBuilder();
        final StringBuilder advanced = new StringBuilder();
        final StringBuilder all = new StringBuilder();

        set.formatHelp(standard, "p", HelpVisibility.STANDARD, 80);
        set.formatHelp(advanced, "p", HelpVisibility.ADVANCED, 80);
        set.formatHelp(all, "p", HelpVisibility.HIDDEN, 80);
        assertAll(
                () -> assertThat(standard).doesNotContain("--secret"),
                () -> assertThat(advanced).doesNotContain("--secret"),
                () -> assertThat(all).contains("--secret"));
    }

    @Test
    @DisplayName("invalid names and widths are rejected before output")
    void validatesArguments() {
        final StringBuilder output = new StringBuilder();
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, "", HelpVisibility.STANDARD, 80)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, "a\nb", HelpVisibility.STANDARD, 80)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, "p", HelpVisibility.STANDARD, 39)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, "p", HelpVisibility.STANDARD, 401)),
                () -> assertThatNullPointerException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(null, "p", HelpVisibility.STANDARD, 80)),
                () -> assertThatNullPointerException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, null, HelpVisibility.STANDARD, 80)),
                () -> assertThatNullPointerException().isThrownBy(() -> StandardOptions.ALL
                        .formatHelp(output, "p", null, 80)));
        assertThat(output).isEmpty();
    }

    @Test
    @DisplayName("appendable I/O failures propagate")
    void propagatesIoFailures() {
        assertThatIOException().isThrownBy(() -> StandardOptions.ALL.formatHelp(
                new FailingAppendable(), "p", HelpVisibility.STANDARD, 80));
    }

    /**
     * Throws for every append operation to verify propagation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Always throws.
         *
         * @param sequence ignored text
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence) throws IOException {
            throw new IOException("expected");
        }

        /**
         * Always throws.
         *
         * @param sequence ignored text
         * @param start ignored start
         * @param end ignored end
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence,
                final int start,
                final int end) throws IOException {
            throw new IOException("expected");
        }

        /**
         * Always throws.
         *
         * @param character ignored character
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws IOException {
            throw new IOException("expected");
        }
    }
}
