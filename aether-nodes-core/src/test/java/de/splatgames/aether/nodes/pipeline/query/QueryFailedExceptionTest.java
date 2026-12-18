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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provider-failure causes, messages and optional-location conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryFailedExceptionTest {

    @Test
    @DisplayName("provider failure retains a non-null cause and converts to AN0513")
    void providerFailureConverts() {
        final QueryFrame frame = QueryExceptionTest.frame();
        final IllegalArgumentException cause = new IllegalArgumentException("broken");
        final QueryFailedException exception = QueryFailedException.of(List.of(frame), cause);

        assertAll(
                () -> assertThat(exception.failedFrame()).isSameAs(frame),
                () -> assertThat(exception.getCause()).isSameAs(cause),
                () -> assertThat(exception.getMessage()).isEqualTo(
                        "query q(1) threw java.lang.IllegalArgumentException: broken"),
                () -> assertThat(exception.toDiagnostic(null).code()).isSameAs(PipelineCodes.QUERY_FAILED),
                () -> assertThat(exception.toDiagnostic(null).labels()).isEmpty(),
                () -> assertThat(exception.toDiagnostic(Span.of(0, 0, 1)).anchorSpan())
                        .isEqualTo(Span.of(0, 0, 1)),
                () -> assertThat(exception.toDiagnostic(null).message().toPlainString())
                        .isEqualTo("query `q(1)` threw `java.lang.IllegalArgumentException`: broken"));
    }

    @Test
    @DisplayName("missing throwable messages use the stable no-message text")
    void missingCauseMessageIsStable() {
        final RuntimeException cause = new RuntimeException();
        final QueryFailedException exception = QueryFailedException.of(List.of(QueryExceptionTest.frame()), cause);

        assertThat(exception.getMessage()).endsWith(": no message");
    }
}
