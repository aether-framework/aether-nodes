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
 * Verifies depth-limit exception state and optional-location conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryDepthExceptionTest {

    @Test
    @DisplayName("depth failure names its limit and innermost frame")
    void depthFailureConverts() {
        final QueryFrame frame = QueryExceptionTest.frame();
        final QueryDepthException exception = QueryDepthException.of(List.of(frame), 4);

        assertAll(
                () -> assertThat(exception.limit()).isEqualTo(4),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("query nesting exceeded the limit of 4 while q(1)"),
                () -> assertThat(exception.toDiagnostic(null).code())
                        .isSameAs(PipelineCodes.QUERY_DEPTH_EXCEEDED),
                () -> assertThat(exception.toDiagnostic(null).labels()).isEmpty(),
                () -> assertThat(exception.toDiagnostic(Span.of(0, 1, 2)).anchorSpan())
                        .isEqualTo(Span.of(0, 1, 2)),
                () -> assertThat(exception.toDiagnostic(null).message().toPlainString())
                        .isEqualTo("query nesting exceeded the limit of 4 while q(1)"));
    }
}
