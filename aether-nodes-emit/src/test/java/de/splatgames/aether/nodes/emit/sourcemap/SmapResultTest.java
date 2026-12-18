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
 * Verifies SMAP result validation and warning conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SmapResultTest {

    @Test
    @DisplayName("zero omissions produce no diagnostic")
    void omitsZeroDiagnostic() {
        final SmapResult result = new SmapResult("SMAP\n", 0);

        assertAll(
                () -> assertThat(result.smap()).isEqualTo("SMAP\n"),
                () -> assertThat(result.omittedMappings()).isZero(),
                () -> assertThat(result.toDiagnostic("Out.java")).isNull());
    }

    @Test
    @DisplayName("non-zero omissions produce a locationless AN0702 warning")
    void createsWarning() {
        final Diagnostic diagnostic = new SmapResult("SMAP\n", 3).toDiagnostic("Out.java");

        assertAll(
                () -> assertThat(diagnostic).isNotNull(),
                () -> assertThat(diagnostic.code()).isSameAs(EmitCodes.MAPPINGS_OMITTED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("3 mappings without a source location omitted from Out.java"),
                () -> assertThat(diagnostic.labels()).isEmpty());
    }

    @Test
    @DisplayName("result and diagnostic inputs validate null and negative values")
    void validatesInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SmapResult(null, 0))
                        .withMessage("smap"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SmapResult("", -1)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SmapResult("", 0).toDiagnostic(null))
                        .withMessage("file"));
    }

    @Test
    @DisplayName("record equality and hashing include SMAP text and omissions")
    void suppliesRecordValueSemantics() {
        final SmapResult result = new SmapResult("SMAP\n", 1);
        final SmapResult equal = new SmapResult("SMAP\n", 1);

        assertAll(
                () -> assertThat(result).isEqualTo(equal),
                () -> assertThat(result.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(result).isNotEqualTo(new SmapResult("OTHER\n", 1)),
                () -> assertThat(result).isNotEqualTo(new SmapResult("SMAP\n", 2)));
    }

    @Test
    @DisplayName("different omission counts retain useful record hash dispersion")
    void hashesDifferentOmissionCountsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int omissions = 0; omissions < 1_000; omissions++) {
            hashes.add(new SmapResult("SMAP\n", omissions).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
