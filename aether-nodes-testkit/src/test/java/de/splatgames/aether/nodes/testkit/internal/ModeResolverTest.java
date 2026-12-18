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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation, normalization and precedence of expectation-mode configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModeResolverTest {

    @Test
    @DisplayName("unset and blank configuration resolves to verify")
    void defaultsToVerify() {
        assertAll(
                () -> assertThat(ModeResolver.resolve(null, null)).isEqualTo(ExpectMode.VERIFY),
                () -> assertThat(ModeResolver.resolve("", " \t ")).isEqualTo(ExpectMode.VERIFY));
    }

    @Test
    @DisplayName("values are stripped and compared without case")
    void normalizesValues() {
        assertAll(
                () -> assertThat(ModeResolver.resolve(" Update ", null)).isEqualTo(ExpectMode.UPDATE),
                () -> assertThat(ModeResolver.resolve(null, " VeRiFy ")).isEqualTo(ExpectMode.VERIFY),
                () -> assertThat(ModeResolver.resolve(" strict ", null)).isEqualTo(ExpectMode.STRICT));
    }

    @Test
    @DisplayName("strict from either source wins over every valid non-strict value")
    void strictAlwaysWins() {
        assertAll(
                () -> assertThat(ModeResolver.resolve("update", "strict")).isEqualTo(ExpectMode.STRICT),
                () -> assertThat(ModeResolver.resolve("strict", "update")).isEqualTo(ExpectMode.STRICT),
                () -> assertThat(ModeResolver.resolve("verify", "strict")).isEqualTo(ExpectMode.STRICT));
    }

    @Test
    @DisplayName("the property wins when neither source selects strict")
    void propertyWins() {
        assertAll(
                () -> assertThat(ModeResolver.resolve("update", "verify")).isEqualTo(ExpectMode.UPDATE),
                () -> assertThat(ModeResolver.resolve("verify", "update")).isEqualTo(ExpectMode.VERIFY),
                () -> assertThat(ModeResolver.resolve("", "update")).isEqualTo(ExpectMode.UPDATE));
    }

    @Test
    @DisplayName("an invalid property is reported with its raw value")
    void rejectsInvalidProperty() {
        assertThatIllegalStateException()
                .isThrownBy(() -> ModeResolver.resolve("bless", null))
                .withMessage("invalid expectation mode \"bless\" in system property aether.expect; "
                        + "accepted values are verify, update and strict");
    }

    @Test
    @DisplayName("an invalid environment value is not hidden by strict property precedence")
    void rejectsInvalidEnvironmentEvenWithStrictProperty() {
        assertThatIllegalStateException()
                .isThrownBy(() -> ModeResolver.resolve("strict", "bless"))
                .withMessage("invalid expectation mode \"bless\" in environment variable AETHER_EXPECT; "
                        + "accepted values are verify, update and strict");
    }

    @Test
    @DisplayName("both invalid sources are reported in property then environment order")
    void reportsBothInvalidSources() {
        assertThatIllegalStateException()
                .isThrownBy(() -> ModeResolver.resolve(" bad property ", "bad environment"))
                .withMessage("invalid expectation mode \" bad property \" in system property aether.expect; "
                        + "invalid expectation mode \"bad environment\" in environment variable AETHER_EXPECT; "
                        + "accepted values are verify, update and strict");
    }
}
