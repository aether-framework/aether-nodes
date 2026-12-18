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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordinary and iteration-limit cycle exception conversions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryCycleExceptionTest {

    @Test
    @DisplayName("ordinary cycle conversion selects AN0510")
    void ordinaryCycleDiagnostic() {
        final QueryFrame frame = QueryExceptionTest.frame();
        final QueryCycle cycle = new QueryCycle(List.of(frame));
        final QueryCycleException exception = QueryCycleException.ofCycle(cycle, List.of(frame));

        assertAll(
                () -> assertThat(exception.cycle()).isSameAs(cycle),
                () -> assertThat(exception.iterationLimitExceeded()).isFalse(),
                () -> assertThat(exception.getMessage()).isEqualTo(
                        "cycle detected while q(1)\n  which again requires q(1)"),
                () -> assertThat(exception.toDiagnostic(Span.of(0, 0, 0)).code())
                        .isSameAs(PipelineCodes.QUERY_CYCLE),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> exception.toDiagnostic(null))
                        .withMessage("primary"));
    }

    @Test
    @DisplayName("iteration-limit conversion selects AN0511 with literal message")
    void iterationLimitDiagnostic() {
        final QueryFrame frame = QueryExceptionTest.frame();
        final QueryCycle cycle = new QueryCycle(List.of(frame));
        final QueryCycleException exception = QueryCycleException.ofIterationLimit(cycle, List.of(frame), 200);

        assertAll(
                () -> assertThat(exception.iterationLimitExceeded()).isTrue(),
                () -> assertThat(exception.getMessage()).isEqualTo("""
                        fixpoint iteration did not converge after 200 iterations
                        cycle detected while q(1)
                          which again requires q(1)"""),
                () -> assertThat(exception.toDiagnostic(Span.of(0, 0, 0)).code())
                        .isSameAs(PipelineCodes.QUERY_FIXPOINT_LIMIT),
                () -> assertThat(exception.toDiagnostic(Span.of(0, 0, 0)).message().toPlainString())
                        .isEqualTo("fixpoint iteration for `q` did not converge after 200 iterations"));
    }
}
