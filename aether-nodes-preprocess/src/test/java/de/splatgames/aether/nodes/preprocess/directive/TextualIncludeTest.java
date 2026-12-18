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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.include.IncludeFailure;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies textual include result validation, identity equality, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextualIncludeTest {

    @Test
    @DisplayName("skipped includes accept only guarded once and cached reasons")
    void skippedIncludesValidateReason() {
        final TextualInclude.Skipped cached = new TextualInclude.Skipped(IncludeEdgeKind.CACHED);
        final TextualInclude.Skipped guarded = new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_GUARDED);
        final TextualInclude.Skipped once = new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_ONCE);

        assertAll(
                () -> assertThat(cached.hashCode()).isEqualTo(1),
                () -> assertThat(guarded.hashCode()).isEqualTo(2),
                () -> assertThat(once.hashCode()).isEqualTo(3),
                () -> assertThat(once).isEqualTo(new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_ONCE)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TextualInclude.Skipped(IncludeEdgeKind.ENTERED))
                        .withMessageContaining("ENTERED"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TextualInclude.Skipped(IncludeEdgeKind.FAILED))
                        .withMessageContaining("FAILED"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TextualInclude.Skipped(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("enter results compare unit identity and distribute hashes by unit index")
    void enterResultsUseUnitIdentity() {
        final SourceMap map = SourceMap.create();
        final SourceUnit firstUnit = map.addRoot(SourceText.of("first", "same"));
        final SourceUnit secondUnit = map.addRoot(SourceText.of("second", "same"));
        final TextualInclude.Enter first = new TextualInclude.Enter(firstUnit);
        final TextualInclude.Enter same = new TextualInclude.Enter(firstUnit);
        final TextualInclude.Enter second = new TextualInclude.Enter(secondUnit);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(0),
                () -> assertThat(second.hashCode()).isEqualTo(1),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("Enter[#0]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TextualInclude.Enter(null))
                        .withMessage("unit"));
    }

    @Test
    @DisplayName("failed results validate components and hash stable failure values")
    void failedResultsValidateAndHashComponents() {
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final ErrorReported firstProof = firstDiagnostics.error(Span.of(0, 0, 0), "first");
        final ErrorReported secondProof = secondDiagnostics.error(Span.of(0, 2, 2), "second");
        firstDiagnostics.finish();
        secondDiagnostics.finish();

        final TextualInclude.Failed first = new TextualInclude.Failed(IncludeFailure.CYCLE, firstProof);
        final TextualInclude.Failed second = new TextualInclude.Failed(IncludeFailure.CYCLE, secondProof);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(1_163_023_051),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TextualInclude.Failed(null, firstProof))
                        .withMessage("failure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TextualInclude.Failed(IncludeFailure.CYCLE, null))
                        .withMessage("proof"));
    }
}
