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

package de.splatgames.aether.nodes.kit.config;

import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in key normalization and path-level SPI result validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyNormalizerTest {

    @Test
    @DisplayName("built-in factories return stable named singletons")
    void returnsNamedSingletons() {
        assertAll(
                () -> assertThat(KeyNormalizer.exact()).isSameAs(KeyNormalizer.exact()),
                () -> assertThat(KeyNormalizer.asciiLowerCase()).isSameAs(KeyNormalizer.asciiLowerCase()),
                () -> assertThat(KeyNormalizer.lowerCaseRoot()).isSameAs(KeyNormalizer.lowerCaseRoot()),
                () -> assertThat(KeyNormalizer.exact()).hasToString("KeyNormalizer.exact()"),
                () -> assertThat(KeyNormalizer.asciiLowerCase()).hasToString("KeyNormalizer.asciiLowerCase()"),
                () -> assertThat(KeyNormalizer.lowerCaseRoot()).hasToString("KeyNormalizer.lowerCaseRoot()"));
    }

    @Test
    @DisplayName("exact normalization preserves every spelling and string identity")
    void exactPreservesIdentity() {
        final String segment = new String("Server");

        assertAll(
                () -> assertThat(KeyNormalizer.exact().normalize(segment)).isSameAs(segment),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyNormalizer.exact().normalize(null))
                        .withMessage("segment"));
    }

    @Test
    @DisplayName("ASCII lower-case maps only A through Z and preserves unchanged identity")
    void asciiLowerCaseIsAsciiOnly() {
        final String unchanged = new String("İ-Ä-K-z");

        assertAll(
                () -> assertThat(KeyNormalizer.asciiLowerCase().normalize("SerVER-42")).isEqualTo("server-42"),
                () -> assertThat(KeyNormalizer.asciiLowerCase().normalize(unchanged)).isSameAs(unchanged),
                () -> assertThat(KeyNormalizer.asciiLowerCase().normalize("İÄK"))
                        .isEqualTo("İÄK"));
    }

    @Test
    @DisplayName("root lower-case is independent of Turkish default locale and remains context-sensitive")
    void rootLowerCaseUsesRootLocale() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));

            assertAll(
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("I")).isEqualTo("i"),
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("İ")).isEqualTo("i̇"),
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("ΟΔΟΣ"))
                            .isEqualTo("οδος"),
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("Σ")).isEqualTo("σ"),
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("ẞ")).isEqualTo("ß"),
                    () -> assertThat(KeyNormalizer.lowerCaseRoot().normalize("K")).isEqualTo("k"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    @DisplayName("path normalization preserves identity only when every segment is unchanged")
    void normalizesWholePaths() {
        final ConfigPath unchanged = ConfigPath.of("server", "port");
        final ConfigPath mixed = ConfigPath.of("Server", "PORT");
        final ConfigPath normalized = KeyNormalizer.asciiLowerCase().normalizePath(mixed);

        assertAll(
                () -> assertThat(KeyNormalizer.asciiLowerCase().normalizePath(unchanged)).isSameAs(unchanged),
                () -> assertThat(normalized).isEqualTo(ConfigPath.of("server", "port")),
                () -> assertThat(normalized).isNotSameAs(mixed),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyNormalizer.exact().normalizePath(null))
                        .withMessage("path"));
    }

    @Test
    @DisplayName("path normalization rejects null and empty SPI results")
    void rejectsInvalidSpiResults() {
        final KeyNormalizer empty = segment -> "";
        final KeyNormalizer missing = segment -> null;

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> empty.normalizePath(ConfigPath.of("server")))
                        .withMessageContaining("returned an empty string for segment \"server\""),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> missing.normalizePath(ConfigPath.of("server")))
                        .withMessageContaining("returned null for segment \"server\""));
    }
}
