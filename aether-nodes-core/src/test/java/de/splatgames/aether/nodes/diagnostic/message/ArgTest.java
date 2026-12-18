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

package de.splatgames.aether.nodes.diagnostic.message;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies eager typed argument capture and locale-independent formatting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgTest {

    @Test
    @DisplayName("factories assign every presentation kind and snapshot character sequences")
    void createsEveryKindEagerly() {
        final StringBuilder mutable = new StringBuilder("value");
        final Arg text = Arg.text("name", mutable);
        mutable.append(" changed");

        assertAll(
                () -> assertThat(text).isEqualTo(new Arg("name", "value", ArgKind.TEXT)),
                () -> assertThat(Arg.code("x", "v").kind()).isEqualTo(ArgKind.CODE),
                () -> assertThat(Arg.symbol("x", "v").kind()).isEqualTo(ArgKind.SYMBOL),
                () -> assertThat(Arg.type("x", "v").kind()).isEqualTo(ArgKind.TYPE),
                () -> assertThat(Arg.keyword("x", "v").kind()).isEqualTo(ArgKind.KEYWORD),
                () -> assertThat(Arg.path("x", "v").kind()).isEqualTo(ArgKind.PATH));
    }

    @Test
    @DisplayName("numbers ignore the default locale and retain JDK spellings")
    void formatsNumbersWithoutLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertAll(
                    () -> assertThat(Arg.number("n", 1_234_567L).value()).isEqualTo("1234567"),
                    () -> assertThat(Arg.number("n", 1234.5).value()).isEqualTo("1234.5"),
                    () -> assertThat(Arg.number("n", -0.0).value()).isEqualTo("-0.0"),
                    () -> assertThat(Arg.number("n", Double.NaN).value()).isEqualTo("NaN"),
                    () -> assertThat(Arg.number("n", 1e7).value()).isEqualTo("1.0E7"));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("only a count of exactly one uses the singular noun")
    void selectsCountNoun() {
        assertAll(
                () -> assertThat(Arg.count("n", 1, "error", "errors").value()).isEqualTo("1 error"),
                () -> assertThat(Arg.count("n", 0, "error", "errors").value()).isEqualTo("0 errors"),
                () -> assertThat(Arg.count("n", -1, "error", "errors").value()).isEqualTo("-1 errors"));
    }

    @Test
    @DisplayName("argument names follow the bounded ASCII placeholder grammar")
    void validatesNamesAndNulls() {
        assertAll(
                () -> assertThat(new Arg("A_1", "v", ArgKind.TEXT).name()).isEqualTo("A_1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Arg.text("1x", "v"))
                        .withMessageContaining("1x"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Arg.text("a".repeat(33), "v"))
                        .withMessageContaining("invalid"),
                () -> assertThatNullPointerException().isThrownBy(() -> Arg.text(null, "v")).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> Arg.text("x", null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> Arg.count("x", 1, null, "xs"))
                        .withMessage("singular"),
                () -> assertThatNullPointerException().isThrownBy(() -> Arg.count("x", 2, "x", null))
                        .withMessage("plural"));
    }
}
