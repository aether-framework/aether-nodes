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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable watch configuration, bounds, and ignore compilation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatchOptionsTest {

    @Test
    @DisplayName("defaults are stable and literal")
    void hasStableDefaults() {
        final WatchOptions options = WatchOptions.defaults();

        assertAll(
                () -> assertThat(options.debounce()).isEqualTo(Duration.ofMillis(50)),
                () -> assertThat(options.pollInterval()).isEqualTo(Duration.ofSeconds(2)),
                () -> assertThat(options.ignored()).extracting(Glob::pattern).containsExactly(
                        "**/*~",
                        "**/.#*",
                        "**/#*#",
                        "**/*.sw[a-px]",
                        "**/4913",
                        "**/*___jb_tmp___",
                        "**/*___jb_old___"),
                () -> assertThat(options.changeSource()).isNull());
    }

    @Test
    @DisplayName("accepts debounce bounds")
    void acceptsDebounceBounds() {
        assertAll(
                () -> assertThat(WatchOptions.defaults().withDebounce(Duration.ZERO).debounce())
                        .isEqualTo(Duration.ZERO),
                () -> assertThat(WatchOptions.defaults().withDebounce(Duration.ofSeconds(60)).debounce())
                        .isEqualTo(Duration.ofSeconds(60)));
    }

    @Test
    @DisplayName("rejects debounce values outside the bounds")
    void rejectsDebounceOutsideBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatchOptions.defaults().withDebounce(Duration.ofNanos(-1)))
                        .withMessage("debounce must be between 0 and 60 s: PT-0.000000001S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatchOptions.defaults().withDebounce(
                                Duration.ofSeconds(60).plusNanos(1)))
                        .withMessage("debounce must be between 0 and 60 s: PT1M0.000000001S"));
    }

    @Test
    @DisplayName("accepts polling interval bounds")
    void acceptsPollingBounds() {
        assertAll(
                () -> assertThat(WatchOptions.defaults().withPollInterval(Duration.ofMillis(1)).pollInterval())
                        .isEqualTo(Duration.ofMillis(1)),
                () -> assertThat(WatchOptions.defaults().withPollInterval(Duration.ofHours(1)).pollInterval())
                        .isEqualTo(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("rejects polling intervals outside the bounds")
    void rejectsPollingOutsideBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatchOptions.defaults().withPollInterval(Duration.ofNanos(999_999)))
                        .withMessage("polling interval must be between 1 ms and 1 h: PT0.000999999S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatchOptions.defaults().withPollInterval(
                                Duration.ofHours(1).plusNanos(1)))
                        .withMessage("polling interval must be between 1 ms and 1 h: PT1H0.000000001S"));
    }

    @Test
    @DisplayName("rejects an invalid ignore pattern with its diagnostic")
    void rejectsInvalidIgnorePattern() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WatchOptions.defaults().withIgnored(List.of("[a")))
                .withMessageStartingWith("invalid ignore pattern [a: ");
    }

    @Test
    @DisplayName("an empty replacement ignore list ignores nothing")
    void acceptsEmptyIgnoreList() {
        assertThat(WatchOptions.defaults().withIgnored(List.of()).ignored()).isEmpty();
    }

    @Test
    @DisplayName("copy methods leave the receiver unchanged")
    void copyMethodsLeaveReceiverUnchanged() {
        final WatchOptions original = WatchOptions.defaults();
        final WatchOptions debounce = original.withDebounce(Duration.ofMillis(100));
        final WatchOptions interval = original.withPollInterval(Duration.ofSeconds(3));
        final WatchOptions ignored = original.withIgnored(List.of("**/generated/**"));
        final WatchOptions custom = original.withChangeSource(() -> ChangeSource.polling(Duration.ofSeconds(1)));

        assertAll(
                () -> assertThat(debounce).isNotSameAs(original),
                () -> assertThat(interval).isNotSameAs(original),
                () -> assertThat(ignored).isNotSameAs(original),
                () -> assertThat(custom).isNotSameAs(original),
                () -> assertThat(original.debounce()).isEqualTo(Duration.ofMillis(50)),
                () -> assertThat(original.pollInterval()).isEqualTo(Duration.ofSeconds(2)),
                () -> assertThat(original.ignored()).hasSize(7),
                () -> assertThat(original.changeSource()).isNull());
    }

    @Test
    @DisplayName("default ignore patterns match editor dotfiles")
    void matchesEditorDotfiles() {
        final WatchOptions options = WatchOptions.defaults();

        assertAll(
                () -> assertThat(matches(options, ".a.calc.swp")).isTrue(),
                () -> assertThat(matches(options, "sub/.a.calc.swx")).isTrue(),
                () -> assertThat(matches(options, "a.calc")).isFalse());
    }

    @Test
    @DisplayName("renders a bounded stable summary")
    void rendersStableSummary() {
        assertThat(WatchOptions.defaults()).hasToString(
                "WatchOptions[debounce=PT0.05S, pollInterval=PT2S, ignored=7, changeSource=platform]");
    }

    @Test
    @DisplayName("rejects null copy arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchOptions.defaults().withDebounce(null))
                        .withMessage("debounce"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchOptions.defaults().withPollInterval(null))
                        .withMessage("interval"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchOptions.defaults().withIgnored(null))
                        .withMessage("patterns"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchOptions.defaults().withIgnored(java.util.Arrays.asList("**/*~", null)))
                        .withMessage("pattern"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchOptions.defaults().withChangeSource(null))
                        .withMessage("factory"));
    }

    /**
     * Reports whether any configured ignore matches a portable relative path.
     *
     * @param options options to search
     * @param path portable relative path
     * @return whether at least one ignore matches
     */
    private static boolean matches(@NotNull final WatchOptions options, @NotNull final String path) {
        return options.ignored().stream().anyMatch(glob -> glob.matches(path));
    }
}
