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

package de.splatgames.aether.nodes.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stackless source-limit failure values and messages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLimitExceptionTest {

    @Test
    @DisplayName("limit failures expose scalar values without a stack or cause")
    void exposesStacklessFailureData() {
        final SourceLimitException exception = new SourceLimitException(SourceLimit.UNITS, 2, 3, null);
        exception.addSuppressed(new RuntimeException("ignored"));

        assertAll(
                () -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNITS),
                () -> assertThat(exception.maximum()).isEqualTo(2L),
                () -> assertThat(exception.actual()).isEqualTo(3L),
                () -> assertThat(exception.site()).isNull(),
                () -> assertThat(exception.getMessage()).isEqualTo("source limit UNITS exceeded: 3 > 2"),
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.getSuppressed()).isEmpty(),
                () -> assertThat(exception.getCause()).isNull());
    }

    @Test
    @DisplayName("site notation is appended to the stable message")
    void includesSourceSiteInMessage() {
        final Span site = Span.of(2, 0, 10);
        final SourceLimitException exception = new SourceLimitException(
                SourceLimit.INCLUDE_DEPTH, 2, 3, site);

        assertAll(
                () -> assertThat(exception.site()).isSameAs(site),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("source limit INCLUDE_DEPTH exceeded: 3 > 2 at #2:0..10"));
    }

    @Test
    @DisplayName("a null limit is rejected before exception construction")
    void rejectsNullLimit() {
        assertThatNullPointerException()
                .isThrownBy(() -> new SourceLimitException(null, 1, 2, null))
                .withMessage("limit");
    }
}
