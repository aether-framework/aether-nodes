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

package de.splatgames.aether.nodes.driver.report;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable SARIF option defaults, copying, validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifOptionsTest {

    @Test
    @DisplayName("defaults enable snippets fingerprints and pretty output only")
    void exposesLiteralDefaults() {
        final SarifOptions options = SarifOptions.defaults();

        assertAll(
                () -> assertThat(options).isSameAs(SarifOptions.defaults()),
                () -> assertThat(options.sourceRoot()).isNull(),
                () -> assertThat(options.emitAbsoluteRoot()).isFalse(),
                () -> assertThat(options.snippets()).isTrue(),
                () -> assertThat(options.markdownMessages()).isFalse(),
                () -> assertThat(options.fullDescriptions()).isFalse(),
                () -> assertThat(options.fingerprints()).isTrue(),
                () -> assertThat(options.prettyPrint()).isTrue(),
                () -> assertThat(options.hashCode()).isEqualTo(-2_065_511_910),
                () -> assertThat(options.toString()).isEqualTo("SarifOptions[sourceRoot=null, "
                        + "emitAbsoluteRoot=false, snippets=true, markdownMessages=false, "
                        + "fullDescriptions=false, fingerprints=true, prettyPrint=true]"));
    }

    @Test
    @DisplayName("builder stores an absolute normalized root and every explicit flag")
    void buildsExplicitOptions() {
        final Path expectedRoot = Path.of("relative", "..", "source").toAbsolutePath().normalize();
        final SarifOptions options = SarifOptions.builder()
                .sourceRoot(Path.of("relative", "..", "source"))
                .emitAbsoluteRoot(true)
                .snippets(false)
                .markdownMessages(true)
                .fullDescriptions(true)
                .fingerprints(false)
                .prettyPrint(false)
                .build();

        assertAll(
                () -> assertThat(options.sourceRoot()).isEqualTo(expectedRoot),
                () -> assertThat(options.emitAbsoluteRoot()).isTrue(),
                () -> assertThat(options.snippets()).isFalse(),
                () -> assertThat(options.markdownMessages()).isTrue(),
                () -> assertThat(options.fullDescriptions()).isTrue(),
                () -> assertThat(options.fingerprints()).isFalse(),
                () -> assertThat(options.prettyPrint()).isFalse());
    }

    @Test
    @DisplayName("toBuilder copies all values and permits one option to change")
    void copiesIntoBuilder() {
        final SarifOptions original = SarifOptions.builder()
                .sourceRoot(Path.of("source"))
                .markdownMessages(true)
                .build();
        final SarifOptions equal = original.toBuilder().build();
        final SarifOptions changed = original.toBuilder().snippets(false).build();

        assertAll(
                () -> assertThat(equal).isEqualTo(original),
                () -> assertThat(equal.hashCode()).isEqualTo(original.hashCode()),
                () -> assertThat(changed).isNotEqualTo(original),
                () -> assertThat(original).isNotEqualTo(null),
                () -> assertThat(original).isNotEqualTo("options"));
    }

    @Test
    @DisplayName("absolute root emission requires a configured source root")
    void validatesAbsoluteRoot() {
        assertThatIllegalStateException()
                .isThrownBy(() -> SarifOptions.builder().emitAbsoluteRoot(true).build())
                .withMessage("emitAbsoluteRoot requires sourceRoot");
    }
}
