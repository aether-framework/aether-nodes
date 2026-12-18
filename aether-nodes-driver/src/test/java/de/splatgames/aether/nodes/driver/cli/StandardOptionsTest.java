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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every standard option declaration and the complete standard set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StandardOptionsTest {

    @Test
    @DisplayName("all standard option declarations expose their exact policies")
    void declaresStandardOptions() {
        assertOption(StandardOptions.OUTPUT, "--output", List.of("-o"), "x", Path.of("x"), Path.of("out"),
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.DIAGNOSTIC_FORMAT, "--diagnostic-format", List.of("--message-format"),
                "short", DiagnosticFormat.SHORT, DiagnosticFormat.HUMAN,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.DIAGNOSTICS_OUTPUT, "--diagnostics-output", List.of(), "d", Path.of("d"), null,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.COLOR, "--color", List.of(), "never", ColorMode.NEVER, ColorMode.AUTO,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.ERROR_LIMIT, "--error-limit", List.of(), "5", 5, 100,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.WARNING_LIMIT, "--warning-limit", List.of(), "5", 5, 100,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.WERROR, "--werror", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.WARN, "--warn", List.of("-W"), "unused", "unused", null,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.APPEND, HelpVisibility.STANDARD);
        assertOption(StandardOptions.ALLOW, "--allow", List.of("-A"), "unused", "unused", null,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.APPEND, HelpVisibility.STANDARD);
        assertOption(StandardOptions.DENY, "--deny", List.of("-D"), "unused", "unused", null,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.APPEND, HelpVisibility.STANDARD);
        assertOption(StandardOptions.FORBID, "--forbid", List.of("-F"), "unused", "unused", null,
                Tracking.AFFECTS_DIAGNOSTICS, Repetition.APPEND, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.CACHE_DIR, "--cache-dir", List.of(), "cache", Path.of("cache"), null,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.NO_CACHE, "--no-cache", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.JOBS, "--jobs", List.of("-j"), "2", 2, null,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.INCLUDE, "--include", List.of(), "src/**", "src/**", null,
                Tracking.AFFECTS_OUTPUT, Repetition.APPEND, HelpVisibility.STANDARD);
        assertOption(StandardOptions.EXCLUDE, "--exclude", List.of(), "out/**", "out/**", null,
                Tracking.AFFECTS_OUTPUT, Repetition.APPEND, HelpVisibility.STANDARD);
        assertOption(StandardOptions.WATCH, "--watch", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.PRINT_PLAN, "--print-plan", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.EXPLAIN_CACHE, "--explain-cache", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.VERIFY_CACHE, "--verify-cache", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.TIMINGS, "--timings", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.ADVANCED);
        assertOption(StandardOptions.CLEAN, "--clean", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.EXPLAIN, "--explain", List.of(), "AN0800", "AN0800", null,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.HELP, "--help", List.of("-h"), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.HELP_ADVANCED, "--help-advanced", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
        assertOption(StandardOptions.VERSION, "--version", List.of(), "true", Boolean.TRUE, Boolean.FALSE,
                Tracking.UNTRACKED, Repetition.LAST_WINS, HelpVisibility.STANDARD);
    }

    @Test
    @DisplayName("the standard set contains 26 keys in canonical long-name order")
    void containsCanonicalKeyOrder() {
        assertThat(StandardOptions.ALL.keys())
                .extracting(OptionKey::longName)
                .containsExactly(
                        "--allow", "--cache-dir", "--clean", "--color", "--deny", "--diagnostic-format",
                        "--diagnostics-output", "--error-limit", "--exclude", "--explain", "--explain-cache",
                        "--forbid", "--help", "--help-advanced", "--include", "--jobs", "--no-cache", "--output",
                        "--print-plan", "--timings", "--verify-cache", "--version", "--warn",
                        "--warning-limit", "--watch", "--werror");
    }

    @Test
    @DisplayName("watch mode conflicts with build-plan printing")
    void declaresWatchPlanConflict() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--watch", "--print-plan")));
        assertAll(
                () -> assertThat(outcome).isInstanceOf(ParseOutcome.Invalid.class),
                () -> assertThat(((ParseOutcome.Invalid) outcome).diagnostics().get(0).code())
                        .hasToString("AN0810"));
    }

    /**
     * Checks one complete standard declaration against literal expectations.
     *
     * @param key option key
     * @param longName canonical spelling
     * @param aliases aliases in declaration order
     * @param raw representative accepted raw value
     * @param parsed expected parsed value
     * @param defaultValue expected default, or {@code null}
     * @param tracking tracking policy
     * @param repetition repetition policy
     * @param visibility help visibility
     * @param <T> option value type
     */
    private static <T> void assertOption(@NotNull final OptionKey<T> key,
            @NotNull final String longName,
            @NotNull final List<String> aliases,
            @NotNull final String raw,
            @NotNull final T parsed,
            @Nullable final T defaultValue,
            @NotNull final Tracking tracking,
            @NotNull final Repetition repetition,
            @NotNull final HelpVisibility visibility) {
        assertAll(
                () -> assertThat(key.longName()).isEqualTo(longName),
                () -> assertThat(key.aliases()).containsExactlyElementsOf(aliases),
                () -> assertThat(key.parser().parse(raw)).isEqualTo(ParsedValue.ok(parsed)),
                () -> assertThat(key.defaultValue()).isEqualTo(defaultValue),
                () -> assertThat(key.tracking()).isEqualTo(tracking),
                () -> assertThat(key.repetition()).isEqualTo(repetition),
                () -> assertThat(key.visibility()).isEqualTo(visibility));
    }
}
