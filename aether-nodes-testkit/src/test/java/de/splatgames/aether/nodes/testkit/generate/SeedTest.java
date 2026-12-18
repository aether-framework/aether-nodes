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

package de.splatgames.aether.nodes.testkit.generate;

import de.splatgames.aether.nodes.testkit.invariant.InvariantViolation;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies seed parsing, precedence and frozen test-name hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SeedTest {

    @Test
    @DisplayName("parses stripped decimal and hexadecimal values")
    void parsesConfiguredValues() {
        assertThat(Seed.resolve(" 42 ", null, "ignored", () -> 7L)).isEqualTo(42L);
        assertThat(Seed.resolve("0x2A", null, "ignored", () -> 7L)).isEqualTo(42L);
        assertThat(Seed.resolve("0xFFFFFFFFFFFFFFFF", null, "ignored", () -> 7L)).isEqualTo(-1L);
        assertThat(Seed.resolve("RANDOM", null, "ignored", () -> 73L)).isEqualTo(73L);
    }

    @Test
    @DisplayName("uses one non-reserved JVM value for the random property spelling")
    void randomPropertyUsesStableJvmValue() {
        final String original = System.getProperty(Seed.PROPERTY);
        System.setProperty(Seed.PROPERTY, "random");
        try {
            final long first = Seed.forTest("SeedTest.randomPropertyUsesStableJvmValue.first");
            final long second = Seed.forTest("SeedTest.randomPropertyUsesStableJvmValue.second");

            assertThat(first).isEqualTo(second).isNotEqualTo(InvariantViolation.NO_SEED);
        } finally {
            if (original == null) {
                System.clearProperty(Seed.PROPERTY);
            } else {
                System.setProperty(Seed.PROPERTY, original);
            }
        }
    }

    @Test
    @DisplayName("property takes precedence and blank property falls back to environment")
    void appliesPrecedence() {
        assertThat(Seed.resolve("1", "2", "ignored", () -> 7L)).isEqualTo(1L);
        assertThat(Seed.resolve(" ", "2", "ignored", () -> 7L)).isEqualTo(2L);
    }

    @Test
    @DisplayName("validates both configured sources before applying precedence")
    void validatesBothSources() {
        assertThatIllegalStateException()
                .isThrownBy(() -> Seed.resolve("bogus", "also", "ignored", () -> 7L))
                .withMessage("invalid seed \"bogus\" in system property aether.seed; "
                        + "invalid seed \"also\" in environment variable AETHER_SEED; "
                        + "accepted values are a decimal long, 0x followed by up to 16 hex digits, or random");
        assertThatIllegalStateException()
                .isThrownBy(() -> Seed.resolve("1", "bogus", "ignored", () -> 7L))
                .withMessageContaining("environment variable AETHER_SEED");
    }

    @Test
    @DisplayName("rejects malformed and reserved spellings")
    void rejectsInvalidSpellings() {
        final String[] invalid = {
                "0x", "0x+1", "0x1_0", "0x١", "-0x1", "4.2", "99999999999999999999",
                "-9223372036854775808", "0x8000000000000000"
        };
        for (final String value : invalid) {
            assertThatIllegalStateException()
                    .as(value)
                    .isThrownBy(() -> Seed.resolve(value, null, "ignored", () -> 7L))
                    .withMessageContaining("invalid seed \"" + value + "\"");
        }
    }

    @Test
    @DisplayName("derives the frozen name-hash goldens")
    void derivesNameHashGoldens() {
        assertThat(Seed.resolve(null, null, "", () -> 7L)).isEqualTo(-3821206274008286514L);
        assertThat(Seed.resolve(null, null, "a", () -> 7L)).isEqualTo(-9005657804632709052L);
        assertThat(Seed.resolve(null, null, "ParserTest.edits", () -> 7L))
                .isEqualTo(-5873767213630230475L);
    }

    @Test
    @DisplayName("forTest uses the same name hash when process seed configuration is absent")
    void forTestUsesNameHashByDefault() {
        Assumptions.assumeTrue(System.getProperty(Seed.PROPERTY) == null,
                "the test JVM has no seed property override");
        Assumptions.assumeTrue(System.getenv(Seed.ENVIRONMENT) == null,
                "the test process has no seed environment override");

        assertThat(Seed.forTest("ParserTest.edits"))
                .isEqualTo(Seed.resolve(null, null, "ParserTest.edits", () -> 7L));
    }

    @Test
    @DisplayName("rejects null test name and random supplier")
    void rejectsNulls() {
        assertThatNullPointerException()
                .isThrownBy(() -> Seed.resolve(null, null, null, () -> 7L))
                .withMessage("testName");
        assertThatNullPointerException()
                .isThrownBy(() -> Seed.resolve(null, null, "name", null))
                .withMessage("random");
        assertThatNullPointerException()
                .isThrownBy(() -> Seed.forTest(null))
                .withMessage("testName");
    }
}
