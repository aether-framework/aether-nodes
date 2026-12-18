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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable shared incremental cancellation signals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryCancelledExceptionTest {

    @Test
    @DisplayName("each reason has one distinct shared stackless exception")
    void reasonsHaveDistinctSharedExceptions() {
        final QueryCancelledException revision = QueryCancelledException.of(CancelReason.NEW_REVISION);
        final QueryCancelledException requested = QueryCancelledException.of(CancelReason.REQUESTED);
        final QueryCancelledException closed = QueryCancelledException.of(CancelReason.CLOSED);

        assertAll(
                () -> assertThat(QueryCancelledException.of(CancelReason.NEW_REVISION)).isSameAs(revision),
                () -> assertThat(QueryCancelledException.of(CancelReason.REQUESTED)).isSameAs(requested),
                () -> assertThat(QueryCancelledException.of(CancelReason.CLOSED)).isSameAs(closed),
                () -> assertThat(revision).isNotSameAs(requested).isNotSameAs(closed),
                () -> assertThat(requested).isNotSameAs(closed),
                () -> assertThat(revision).isInstanceOf(CancelledException.class),
                () -> assertThat(revision.reason()).isEqualTo(CancelReason.NEW_REVISION),
                () -> assertThat(requested.reason()).isEqualTo(CancelReason.REQUESTED),
                () -> assertThat(closed.reason()).isEqualTo(CancelReason.CLOSED));
    }

    @Test
    @DisplayName("messages identify the exact incremental cancellation reason")
    void messagesIdentifyReasons() {
        assertAll(
                () -> assertThat(QueryCancelledException.of(CancelReason.NEW_REVISION))
                        .hasMessage("query cancelled: a new revision is being prepared"),
                () -> assertThat(QueryCancelledException.of(CancelReason.REQUESTED))
                        .hasMessage("query cancelled: the request was cancelled"),
                () -> assertThat(QueryCancelledException.of(CancelReason.CLOSED))
                        .hasMessage("query cancelled: the engine is closing"));
    }

    @Test
    @DisplayName("shared exceptions cannot retain throwable state")
    void sharedExceptionsCannotRetainThrowableState() {
        final QueryCancelledException exception = QueryCancelledException.of(CancelReason.REQUESTED);
        exception.addSuppressed(new RuntimeException("ignored"));

        assertAll(
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.getSuppressed()).isEmpty(),
                () -> assertThat(exception.getCause()).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> exception.initCause(new RuntimeException("ignored"))));
    }

    @Test
    @DisplayName("factory rejects a null reason by parameter name")
    void factoryRejectsNullReason() {
        assertThatNullPointerException().isThrownBy(() -> QueryCancelledException.of(null)).withMessage("reason");
    }
}
