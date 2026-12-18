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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies successful and invalid parsed value variants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParsedValueTest {

    @Test
    @DisplayName("factories create the corresponding immutable records")
    void createsVariants() {
        assertAll(
                () -> assertThat(ParsedValue.ok("value")).isEqualTo(new ParsedValue.Ok<>("value")),
                () -> assertThat(ParsedValue.<String>invalid("expected text"))
                        .isEqualTo(new ParsedValue.Invalid<>("expected text")));
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    @DisplayName("null variant components are rejected")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ParsedValue.ok(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ParsedValue.Ok<>(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> ParsedValue.invalid(null))
                        .withMessage("reason"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ParsedValue.Invalid<>(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("invalid reasons must be non-empty and single-line")
    void validatesInvalidReasons() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ParsedValue.invalid(""))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ParsedValue.invalid("bad\nvalue"))
                        .withMessageContaining("single line"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ParsedValue.invalid("bad\rvalue"))
                        .withMessageContaining("single line"));
    }
}
