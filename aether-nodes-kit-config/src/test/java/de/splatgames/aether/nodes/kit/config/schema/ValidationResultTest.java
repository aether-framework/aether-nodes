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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation-result accessors, structural value semantics, hashes, and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValidationResultTest {

    @Test
    @DisplayName("accessors and error state expose every result component")
    void exposesComponents() {
        final Diagnostics collector = Diagnostics.create();
        collector.error("invalid");
        final DiagnosticList diagnostics = collector.finish();
        final ResolvedConfig remainder = oneEntry();
        final ValidationResult result = new ValidationResult(diagnostics, remainder, 5);

        assertAll(
                () -> assertThat(result.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.remainder()).isSameAs(remainder),
                () -> assertThat(result.checkedEntries()).isEqualTo(5),
                () -> assertThat(result.toString())
                        .isEqualTo("ValidationResult[1 diagnostic, 5 checked, 1 remaining]"));
    }

    @Test
    @DisplayName("equality and hashing include diagnostics remainder and checked count")
    void comparesAndHashesEveryComponent() {
        final ValidationResult first = new ValidationResult(DiagnosticList.empty(), ResolvedConfig.empty(), 1);
        final ValidationResult equal = new ValidationResult(DiagnosticList.empty(), ResolvedConfig.empty(), 1);
        final ValidationResult anotherCount = new ValidationResult(DiagnosticList.empty(), ResolvedConfig.empty(), 2);
        final ValidationResult anotherRemainder = new ValidationResult(DiagnosticList.empty(), oneEntry(), 1);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(anotherCount.hashCode()),
                () -> assertThat(first).isNotEqualTo(anotherCount).isNotEqualTo(anotherRemainder),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("result"),
                () -> assertThat(first.toString())
                        .isEqualTo("ValidationResult[0 diagnostics, 1 checked, 0 remaining]"));
    }

    @Test
    @DisplayName("construction rejects a negative checked-entry count")
    void rejectsNegativeCheckedCount() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValidationResult(DiagnosticList.empty(), ResolvedConfig.empty(), -1))
                .withMessage("checkedEntries must be non-negative, got -1");
    }

    /**
     * Resolves one deterministic entry for remainder tests.
     *
     * @return a configuration containing {@code x = 1}
     */
    @NotNull
    private static ResolvedConfig oneEntry() {
        return LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("x"), IntegerValue.of(1), null)
                .build()
                .resolve()
                .configOrThrow();
    }
}
