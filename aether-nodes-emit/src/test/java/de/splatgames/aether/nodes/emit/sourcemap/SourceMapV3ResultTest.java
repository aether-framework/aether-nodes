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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.emit.EmitCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Source Map v3 result validation and warning conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapV3ResultTest {

    @Test
    @DisplayName("zero omissions produce no diagnostic")
    void omitsZeroDiagnostic() {
        final SourceMapV3Result result = new SourceMapV3Result("{}", 0);

        assertAll(
                () -> assertThat(result.json()).isEqualTo("{}"),
                () -> assertThat(result.omittedMappings()).isZero(),
                () -> assertThat(result.toDiagnostic("out.js")).isNull());
    }

    @Test
    @DisplayName("singular and plural omission warnings use AN0702")
    void createsWarning() {
        final Diagnostic singular = new SourceMapV3Result("{}", 1).toDiagnostic("out.js");
        final Diagnostic plural = new SourceMapV3Result("{}", 3).toDiagnostic("out.js");

        assertAll(
                () -> assertThat(singular).isNotNull(),
                () -> assertThat(singular.code()).isSameAs(EmitCodes.MAPPINGS_OMITTED),
                () -> assertThat(singular.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(singular.message().toPlainString())
                        .isEqualTo("1 mapping without a source location omitted from out.js"),
                () -> assertThat(singular.labels()).isEmpty(),
                () -> assertThat(plural.message().toPlainString())
                        .isEqualTo("3 mappings without a source location omitted from out.js"));
    }

    @Test
    @DisplayName("result and diagnostic inputs validate null and negative values")
    void validatesInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceMapV3Result(null, 0))
                        .withMessage("json"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SourceMapV3Result("{}", -1)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceMapV3Result("{}", 0).toDiagnostic(null))
                        .withMessage("file"));
    }

    @Test
    @DisplayName("record equality and hashing include JSON and omissions")
    void suppliesRecordValueSemantics() {
        final SourceMapV3Result result = new SourceMapV3Result("{}", 1);
        final SourceMapV3Result equal = new SourceMapV3Result("{}", 1);

        assertAll(
                () -> assertThat(result).isEqualTo(equal),
                () -> assertThat(result.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(result).isNotEqualTo(new SourceMapV3Result("[]", 1)),
                () -> assertThat(result).isNotEqualTo(new SourceMapV3Result("{}", 2)));
    }

    @Test
    @DisplayName("different omission counts retain useful record hash dispersion")
    void hashesDifferentOmissionCountsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int omissions = 0; omissions < 1_000; omissions++) {
            hashes.add(new SourceMapV3Result("{}", omissions).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
