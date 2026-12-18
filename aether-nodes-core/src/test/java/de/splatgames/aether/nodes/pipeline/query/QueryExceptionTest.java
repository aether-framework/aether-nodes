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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared stackless and immutable query-exception behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryExceptionTest {

    @Test
    @DisplayName("query exceptions are stackless, suppress nothing and copy frames")
    void commonRepresentation() {
        final QueryFrame frame = frame();
        final QueryException exception = QueryDepthException.of(List.of(frame), 1);
        exception.addSuppressed(new IllegalStateException("ignored"));

        assertAll(
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.getSuppressed()).isEmpty(),
                () -> assertThat(exception.frames()).containsExactly(frame),
                () -> assertThatThrownBy(() -> exception.frames().add(frame))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    /**
     * Builds one stable frame for exception tests.
     *
     * @return one query frame
     */
    @NotNull
    static QueryFrame frame() {
        final QueryDef<Integer, Integer> definition = QueryDef.of("q", (context, key) -> key);
        return new QueryFrame(definition, 1, "q(1)");
    }
}
