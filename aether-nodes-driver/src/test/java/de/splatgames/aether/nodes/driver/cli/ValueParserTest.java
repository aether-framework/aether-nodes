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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies strict built-in option value parsers and their literal reasons.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueParserTest {

    @Test
    @DisplayName("string parsing accepts every input unchanged")
    void parsesStrings() {
        assertAll(
                () -> assertThat(ValueParser.string().parse("")).isEqualTo(ParsedValue.ok("")),
                () -> assertThat(ValueParser.string().parse(" a ")).isEqualTo(ParsedValue.ok(" a ")),
                () -> assertThatNullPointerException().isThrownBy(() -> ValueParser.string().parse(null))
                        .withMessage("raw"));
    }

    @Test
    @DisplayName("integer parsing accepts only bounded ASCII decimal text")
    void parsesIntegers() {
        final ValueParser<Integer> parser = ValueParser.integer(1, 512);
        final String reason = "expected an integer in 1..512";
        assertAll(
                () -> assertThat(parser.parse("1")).isEqualTo(ParsedValue.ok(1)),
                () -> assertThat(parser.parse("512")).isEqualTo(ParsedValue.ok(512)),
                () -> assertThat(parser.parse("0")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("513")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("+5")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse(" 5")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("5 ")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("1_0")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("١")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("-")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("9".repeat(100_000))).isEqualTo(ParsedValue.invalid(reason)));
    }

    @Test
    @DisplayName("integer parsing handles negative and extreme int values")
    void parsesSignedIntegerBoundaries() {
        assertAll(
                () -> assertThat(ValueParser.integer(-5, 5).parse("-5")).isEqualTo(ParsedValue.ok(-5)),
                () -> assertThat(ValueParser.integer(Integer.MIN_VALUE, Integer.MAX_VALUE).parse("-2147483648"))
                        .isEqualTo(ParsedValue.ok(Integer.MIN_VALUE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ValueParser.integer(3, 2))
                        .withMessageContaining("minimum"));
    }

    @Test
    @DisplayName("size parsing applies binary suffixes and detects overflow")
    void parsesSizes() {
        final ValueParser<Long> parser = ValueParser.size();
        final String reason = "expected a size such as 4096, 64k, 16m or 1g";
        assertAll(
                () -> assertThat(parser.parse("4096")).isEqualTo(ParsedValue.ok(4_096L)),
                () -> assertThat(parser.parse("64k")).isEqualTo(ParsedValue.ok(65_536L)),
                () -> assertThat(parser.parse("16m")).isEqualTo(ParsedValue.ok(16_777_216L)),
                () -> assertThat(parser.parse("1g")).isEqualTo(ParsedValue.ok(1_073_741_824L)),
                () -> assertThat(parser.parse("1T")).isEqualTo(ParsedValue.ok(1_099_511_627_776L)),
                () -> assertThat(parser.parse("8388607t")).isEqualTo(ParsedValue.ok(9_223_370_937_343_148_032L)),
                () -> assertThat(parser.parse("8388608t")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("-1")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("1kb")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("")).isEqualTo(ParsedValue.invalid(reason)));
    }

    @Test
    @DisplayName("duration parsing accepts one lower-case unit and detects overflow")
    void parsesDurations() {
        final ValueParser<Duration> parser = ValueParser.duration();
        final String reason = "expected a duration such as 500ms, 2s, 5m or 1h";
        assertAll(
                () -> assertThat(parser.parse("500ms")).isEqualTo(ParsedValue.ok(Duration.ofMillis(500))),
                () -> assertThat(parser.parse("2s")).isEqualTo(ParsedValue.ok(Duration.ofSeconds(2))),
                () -> assertThat(parser.parse("5m")).isEqualTo(ParsedValue.ok(Duration.ofMinutes(5))),
                () -> assertThat(parser.parse("1h")).isEqualTo(ParsedValue.ok(Duration.ofHours(1))),
                () -> assertThat(parser.parse("0s")).isEqualTo(ParsedValue.ok(Duration.ZERO)),
                () -> assertThat(parser.parse("9223372036854775807ms"))
                        .isEqualTo(ParsedValue.ok(Duration.ofMillis(Long.MAX_VALUE))),
                () -> assertThat(parser.parse("9223372036854775808ms")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("9223372036854775807h")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("1m30s")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("2S")).isEqualTo(ParsedValue.invalid(reason)),
                () -> assertThat(parser.parse("2")).isEqualTo(ParsedValue.invalid(reason)));
    }

    @Test
    @DisplayName("path parsing keeps unresolved paths and explains syntax failures")
    void parsesPaths() {
        final ValueParser<Path> parser = ValueParser.path();
        final String platformReason = assertThrows(InvalidPathException.class, () -> Path.of("a\0b")).getReason();
        assertAll(
                () -> assertThat(parser.parse("a/../b")).isEqualTo(ParsedValue.ok(Path.of("a/../b"))),
                () -> assertThat(parser.parse("")).isEqualTo(ParsedValue.invalid("expected a non-empty path")),
                () -> assertThat(parser.parse("a\0b"))
                        .isEqualTo(ParsedValue.invalid("invalid path: " + platformReason)));
    }

    @Test
    @DisplayName("boolean parsing accepts only exact lower-case words")
    void parsesBooleans() {
        final ValueParser<Boolean> parser = ValueParser.bool();
        final ParsedValue<Boolean> invalid = ParsedValue.invalid("expected true or false");
        assertAll(
                () -> assertThat(parser.parse("true")).isEqualTo(ParsedValue.ok(Boolean.TRUE)),
                () -> assertThat(parser.parse("false")).isEqualTo(ParsedValue.ok(Boolean.FALSE)),
                () -> assertThat(parser.parse("TRUE")).isEqualTo(invalid),
                () -> assertThat(parser.parse("1")).isEqualTo(invalid),
                () -> assertThat(parser.parse("")).isEqualTo(invalid));
    }

    @Test
    @DisplayName("choice parsing uses declaration-order kebab-case spellings")
    void parsesChoices() {
        final ValueParser<ColorMode> parser = ValueParser.choice(ColorMode.class);
        assertAll(
                () -> assertThat(parser.parse("auto")).isEqualTo(ParsedValue.ok(ColorMode.AUTO)),
                () -> assertThat(parser.parse("always")).isEqualTo(ParsedValue.ok(ColorMode.ALWAYS)),
                () -> assertThat(parser.parse("never")).isEqualTo(ParsedValue.ok(ColorMode.NEVER)),
                () -> assertThat(parser.parse("AUTO"))
                        .isEqualTo(ParsedValue.invalid("expected one of auto, always, never")));
    }

    @Test
    @DisplayName("choice parsing rejects empty and colliding enum vocabularies")
    void rejectsInvalidChoiceTypes() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ValueParser.choice(null)).withMessage("type"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ValueParser.choice(EmptyChoice.class))
                        .withMessageContaining("no enum constants"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ValueParser.choice(CollidingChoice.class))
                        .withMessageContaining("duplicate spelling ab"));
    }

    /**
     * Supplies an enum with no valid choices.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EmptyChoice {
    }

    /**
     * Supplies two names that collide after lower-case conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum CollidingChoice {

        /**
         * First declaration.
         */
        AB,

        /**
         * Colliding declaration.
         */
        Ab
    }
}
