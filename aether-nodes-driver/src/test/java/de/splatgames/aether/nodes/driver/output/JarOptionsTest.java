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

package de.splatgames.aether.nodes.driver.output;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies reproducible timestamp normalization, manifest validation, and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarOptionsTest {

    @Test
    @DisplayName("defaults use compressed entries, the minimum timestamp, and no extra attributes")
    void providesDefaults() {
        final JarOptions options = JarOptions.reproducible(Map.of());
        assertAll(
                () -> assertThat(options.timestamp()).isEqualTo(Instant.parse("1980-01-01T00:00:02Z")),
                () -> assertThat(options.compressed()).isTrue(),
                () -> assertThat(options.manifestAttributes()).isEmpty());
    }

    @Test
    @DisplayName("SOURCE_DATE_EPOCH clamps first and floors to even seconds")
    void normalizesEpoch() {
        assertAll(
                () -> assertThat(JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", "0")).timestamp())
                        .isEqualTo(Instant.parse("1980-01-01T00:00:02Z")),
                () -> assertThat(JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", "4102444799")).timestamp())
                        .isEqualTo(Instant.parse("2099-12-31T23:59:58Z")),
                () -> assertThat(JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", "946684801")).timestamp())
                        .isEqualTo(Instant.parse("2000-01-01T00:00:00Z")),
                () -> assertThat(JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", "")).timestamp())
                        .isEqualTo(JarOptions.DEFAULT_TIMESTAMP),
                () -> assertThat(JarOptions.reproducible(Map.of()).withTimestamp(
                        Instant.parse("2000-01-01T00:00:03.999Z")).timestamp())
                        .isEqualTo(Instant.parse("2000-01-01T00:00:02Z")));
    }

    @Test
    @DisplayName("malformed SOURCE_DATE_EPOCH values are rejected literally")
    void rejectsMalformedEpoch() {
        final String[] values = {"abc", "1.5", "99999999999999999999"};
        for (final String value : values) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", value)))
                    .withMessage("SOURCE_DATE_EPOCH \"" + value + "\" is not an integer number of seconds");
        }
    }

    @Test
    @DisplayName("manifest names accept 70 characters and reject 71 or reserved version spelling")
    void validatesAttributeNames() {
        final JarOptions options = JarOptions.reproducible(Map.of());
        assertAll(
                () -> assertThat(options.withManifestAttribute("A".repeat(69), "x")
                        .manifestAttributes()).containsKey("A".repeat(69)),
                () -> assertThat(options.withManifestAttribute("A".repeat(70), "x")
                        .manifestAttributes()).containsKey("A".repeat(70)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("A".repeat(71), "x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("manifest-version", "2"))
                        .withMessage("Manifest-Version is written automatically"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("-Bad", "x")));
    }

    @Test
    @DisplayName("manifest values reject line controls, unpaired surrogates, and excess length")
    void validatesAttributeValues() {
        final JarOptions options = JarOptions.reproducible(Map.of());
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("X", "a\nb")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("X", "a\0b")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("X", "a\uD800")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withManifestAttribute("X", "a".repeat(65_536))));
    }

    @Test
    @DisplayName("case-insensitive replacement keeps first spelling and position")
    void replacesAttributeInPlace() {
        final JarOptions options = JarOptions.reproducible(Map.of())
                .withManifestAttribute("Main-Class", "first")
                .withManifestAttribute("X-Test", "middle")
                .withManifestAttribute("main-class", "second");
        assertAll(
                () -> assertThat(options.manifestAttributes().keySet())
                        .containsExactly("Main-Class", "X-Test"),
                () -> assertThat(options.manifestAttributes()).containsEntry("Main-Class", "second"),
                () -> assertThatThrownBy(() -> options.manifestAttributes().put("Y", "z"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("copies have order-sensitive value equality and bounded summaries")
    void implementsValueSemantics() {
        final JarOptions first = JarOptions.reproducible(Map.of())
                .withCompression(false)
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2");
        final JarOptions same = JarOptions.reproducible(Map.of())
                .withCompression(false)
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2");
        final JarOptions reordered = JarOptions.reproducible(Map.of())
                .withCompression(false)
                .withManifestAttribute("B", "2")
                .withManifestAttribute("A", "1");
        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(reordered),
                () -> assertThat(first.toString()).isEqualTo(
                        "JarOptions[timestamp=1980-01-01T00:00:02Z, compressed=false, manifestAttributes=2]"));
    }

    @Test
    @DisplayName("factories and copy methods reject null parameters")
    void rejectsNulls() {
        final JarOptions options = JarOptions.reproducible(Map.of());
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JarOptions.reproducible(null))
                        .withMessage("environment"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withTimestamp(null))
                        .withMessage("instant"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withManifestAttribute(null, "x"))
                        .withMessage("name"));
    }
}
