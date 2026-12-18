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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed option declarations, builder validation, and identity semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OptionKeyTest {

    @Test
    @DisplayName("value options expose all declaration defaults")
    void exposesValueDefaults() {
        final OptionKey<String> key = OptionKey.value("--name", ValueParser.string()).build();
        assertAll(
                () -> assertThat(key.longName()).isEqualTo("--name"),
                () -> assertThat(key.aliases()).isEmpty(),
                () -> assertThat(key.parser().parse("x")).isEqualTo(ParsedValue.ok("x")),
                () -> assertThat(key.isFlag()).isFalse(),
                () -> assertThat(key.isRequired()).isFalse(),
                () -> assertThat(key.defaultValue()).isNull(),
                () -> assertThat(key.repetition()).isEqualTo(Repetition.LAST_WINS),
                () -> assertThat(key.tracking()).isEqualTo(Tracking.AFFECTS_OUTPUT),
                () -> assertThat(key.visibility()).isEqualTo(HelpVisibility.STANDARD),
                () -> assertThat(key.group()).isEqualTo("Options"),
                () -> assertThat(key.metavar()).isEqualTo("value"),
                () -> assertThat(key.help()).isEmpty(),
                () -> assertThat(key.adjacentShort()).isEqualTo(-1),
                () -> assertThat(key.toString()).isEqualTo("OptionKey[--name]"));
    }

    @Test
    @DisplayName("flags use strict booleans and default to false")
    void exposesFlagDefaults() {
        final OptionKey<Boolean> flag = OptionKey.flag("--verbose").build();
        assertAll(
                () -> assertThat(flag.isFlag()).isTrue(),
                () -> assertThat(flag.defaultValue()).isFalse(),
                () -> assertThat(flag.parser().parse("true")).isEqualTo(ParsedValue.ok(Boolean.TRUE)));
    }

    @Test
    @DisplayName("builder customizations are frozen into the key")
    void freezesCustomizations() {
        final OptionKey<Integer> key = OptionKey.value("--level", ValueParser.integer(0, 9))
                .alias("-l")
                .alias("--opt-level")
                .adjacentShort('L')
                .metavar("level")
                .help("optimisation level")
                .repetition(Repetition.ERROR)
                .tracking(Tracking.AFFECTS_DIAGNOSTICS)
                .visibility(HelpVisibility.ADVANCED)
                .group("Build")
                .required()
                .canonical(value -> "L" + value)
                .build();
        assertAll(
                () -> assertThat(key.aliases()).containsExactly("-l", "--opt-level", "-L"),
                () -> assertThat(key.adjacentShort()).isEqualTo('L'),
                () -> assertThat(key.metavar()).isEqualTo("level"),
                () -> assertThat(key.help()).isEqualTo("optimisation level"),
                () -> assertThat(key.repetition()).isEqualTo(Repetition.ERROR),
                () -> assertThat(key.tracking()).isEqualTo(Tracking.AFFECTS_DIAGNOSTICS),
                () -> assertThat(key.visibility()).isEqualTo(HelpVisibility.ADVANCED),
                () -> assertThat(key.group()).isEqualTo("Build"),
                () -> assertThat(key.isRequired()).isTrue(),
                () -> assertThat(key.canonicalValue(3)).isEqualTo("L3"));
    }

    @Test
    @DisplayName("a second adjacent declaration replaces its implicit alias")
    void replacesAdjacentShortForm() {
        final OptionKey<String> key = OptionKey.value("--warn", ValueParser.string())
                .adjacentShort('W')
                .adjacentShort('A')
                .build();
        assertAll(
                () -> assertThat(key.adjacentShort()).isEqualTo('A'),
                () -> assertThat(key.aliases()).containsExactly("-A"));
    }

    @Test
    @DisplayName("keys retain identity equality even with equal declarations")
    void usesIdentityEquality() {
        final OptionKey<String> first = OptionKey.value("--name", ValueParser.string()).build();
        final OptionKey<String> second = OptionKey.value("--name", ValueParser.string()).build();
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("long names enforce grammar and the 64-character limit")
    void validatesLongNames() {
        final String atLimit = "--" + "a".repeat(62);
        assertThat(OptionKey.value(atLimit, ValueParser.string()).build().longName()).isEqualTo(atLimit);
        final String[] invalid = {
            null, "", "-x", "--", "--A", "--a_", "--a--b", "--a-", "---a", "--" + "a".repeat(63)
        };
        for (final String name : invalid) {
            if (name == null) {
                assertThatNullPointerException()
                        .isThrownBy(() -> OptionKey.value(null, ValueParser.string()))
                        .withMessage("longName");
            } else {
                assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionKey.value(name, ValueParser.string()))
                        .withMessageContaining(name);
            }
        }
    }

    @Test
    @DisplayName("aliases reject invalid, duplicate, and canonical spellings")
    void validatesAliases() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> OptionKey.value("--x", ValueParser.string()).alias(null))
                        .withMessage("alias"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionKey.value("--x", ValueParser.string()).alias("x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionKey.value("--x", ValueParser.string()).alias("--x"))
                        .withMessageContaining("duplicate"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).alias("-x").alias("-x"))
                        .withMessageContaining("duplicate"));
    }

    @Test
    @DisplayName("adjacent short forms accept only ASCII letters and digits")
    void validatesAdjacentShortForms() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).adjacentShort('_')),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .flag("--x").adjacentShort('x').build())
                        .withMessageContaining("flag"));
    }

    @Test
    @DisplayName("metavar, help, and group text enforce their grammars")
    void validatesDisplayText() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).metavar("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).metavar("A")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).metavar("a".repeat(33))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).help("a\nb")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).group("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).group("a\rb")));
    }

    @Test
    @DisplayName("default help text must be a single line")
    void rejectsMultilineDefaultHelpText() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).defaultValue("a\nb").build())
                        .withMessageContaining("default help text"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).defaultValue("a")
                        .canonical(value -> "a\rb").build())
                        .withMessageContaining("default help text"));
    }

    @Test
    @DisplayName("combined builder policies reject contradictory declarations")
    void rejectsContradictoryPolicies() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).defaultValue("x")
                        .repetition(Repetition.APPEND).build())
                        .withMessageContaining("APPEND"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).defaultValue("x").required().build())
                        .withMessageContaining("required"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OptionKey
                        .flag("--x").repetition(Repetition.APPEND).defaultValue(null).build())
                        .withMessageContaining("flag"));
    }

    @Test
    @DisplayName("defaults require a built-in or declared canonical form")
    void rejectsUnsupportedDefaultCanonicalValues() {
        final ValueParser<Object> parser = raw -> ParsedValue.ok(new StringBuilder(raw.length()).append(raw));
        assertThatThrownBy(() -> OptionKey.value("--thing", parser)
                .defaultValue(new StringBuilder(1).append('x')).build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("option --thing")
                .hasMessageContaining("OptionKey.Builder.canonical");
    }

    @Test
    @DisplayName("build is terminal for every builder operation")
    void enforcesSingleUseBuilder() {
        final OptionKey.Builder<String> builder = OptionKey.value("--x", ValueParser.string());
        final OptionKey<String> key = builder.build();
        assertThat(key.longName()).isEqualTo("--x");
        assertAll(
                () -> assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> builder.help("x")).isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("reference configuration inputs are rejected by name")
    void rejectsNullConfiguration() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> OptionKey.value("--x", null)).withMessage("parser"),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).repetition(null)).withMessage("repetition"),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).tracking(null)).withMessage("tracking"),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).visibility(null)).withMessage("visibility"),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionKey
                        .value("--x", ValueParser.string()).canonical(null)).withMessage("form"));
    }
}
