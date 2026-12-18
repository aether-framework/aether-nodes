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
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive outcome singleton, validation, identity, hashing, and bounded rendering contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveOutcomeTest {

    @Test
    @DisplayName("the done outcome is shared")
    void doneOutcomeIsShared() {
        assertThat(DirectiveOutcome.done()).isSameAs(DirectiveOutcome.done());
    }

    @Test
    @DisplayName("record outcomes reject every required null component")
    void recordOutcomesRejectNullComponents() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = diagnostics.error(Span.of(0, 0, 0), "failed");
        diagnostics.finish();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOutcome.EmitCopy(null))
                        .withMessage("span"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOutcome.EmitText(null, Span.of(0, 0, 0)))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOutcome.EmitText("", null))
                        .withMessage("anchor"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOutcome.Enter(null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOutcome.Failed(null))
                        .withMessage("proof"),
                () -> assertThat(new DirectiveOutcome.Failed(proof).proof()).isSameAs(proof));
    }

    @Test
    @DisplayName("emit-text rendering is bounded even for a one-megabyte value")
    void emitTextRenderingIsBounded() {
        final DirectiveOutcome.EmitText outcome = new DirectiveOutcome.EmitText(
                "x".repeat(1_000_000), Span.of(0, 4, 5));

        assertThat(outcome.toString()).isEqualTo("EmitText[1000000 chars, anchor=#0:4..5]");
    }

    @Test
    @DisplayName("enter outcomes compare unit identity and hash stable unit indices")
    void enterOutcomesUseUnitIdentity() {
        final SourceMap map = SourceMap.create();
        final SourceUnit firstUnit = map.addRoot(SourceText.of("first", "same"));
        final SourceUnit secondUnit = map.addRoot(SourceText.of("second", "same"));
        final DirectiveOutcome.Enter first = new DirectiveOutcome.Enter(firstUnit);
        final DirectiveOutcome.Enter same = new DirectiveOutcome.Enter(firstUnit);
        final DirectiveOutcome.Enter second = new DirectiveOutcome.Enter(secondUnit);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(0),
                () -> assertThat(second.hashCode()).isEqualTo(1),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("Enter[#0]"));
    }
}
