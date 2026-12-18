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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value-origin indices and source names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueOriginTest {

    @Test
    @DisplayName("valid origins retain their exact provenance")
    void retainsValidOrigins() {
        assertAll(
                () -> assertThat(new ValueOrigin.Default()).isEqualTo(new ValueOrigin.Default()),
                () -> assertThat(new ValueOrigin.Environment("CALC_OPTIONS", 2).tokenIndex()).isEqualTo(2),
                () -> assertThat(new ValueOrigin.CommandLine(3).argumentIndex()).isEqualTo(3),
                () -> assertThat(new ValueOrigin.ArgumentFile(Path.of("args.txt"), 4, 1).line()).isEqualTo(4),
                () -> assertThat(new ValueOrigin.Api()).isEqualTo(new ValueOrigin.Api()));
    }

    @Test
    @DisplayName("environment origins require a non-empty name and non-negative index")
    void validatesEnvironmentOrigin() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new ValueOrigin.Environment(null, 0))
                        .withMessage("variable"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ValueOrigin.Environment("", 0))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ValueOrigin.Environment("X", -1))
                        .withMessageContaining("non-negative"));
    }

    @Test
    @DisplayName("command-line origins require a non-negative index")
    void validatesCommandLineOrigin() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValueOrigin.CommandLine(-1))
                .withMessageContaining("non-negative");
    }

    @Test
    @DisplayName("argument-file origins require a file, positive line, and non-negative index")
    void validatesArgumentFileOrigin() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ValueOrigin.ArgumentFile(null, 1, 0)).withMessage("file"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ValueOrigin.ArgumentFile(Path.of("a"), 0, 0))
                        .withMessageContaining("positive"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ValueOrigin.ArgumentFile(Path.of("a"), 1, -1))
                        .withMessageContaining("non-negative"));
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    @DisplayName("option occurrences reject null components and negative sequences")
    void validatesOptionValue() {
        final OptionKey<String> key = OptionKey.value("--x", ValueParser.string()).build();
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OptionValue<>(null, "x", new ValueOrigin.Api(), 0))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OptionValue<>(key, null, new ValueOrigin.Api(), 0))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OptionValue<>(key, "x", null, 0)).withMessage("origin"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new OptionValue<>(key, "x", new ValueOrigin.Api(), -1))
                        .withMessageContaining("non-negative"));
    }
}
