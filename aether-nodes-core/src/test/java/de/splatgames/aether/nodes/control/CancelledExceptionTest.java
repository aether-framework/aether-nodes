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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared stackless cancellation and protected subclass construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancelledExceptionTest {

    @Test
    @DisplayName("shared returns one immutable stackless cancellation signal")
    void sharedIsStacklessAndReusable() {
        final CancelledException shared = CancelledException.shared();
        shared.addSuppressed(new IllegalStateException("ignored"));
        shared.setStackTrace(new StackTraceElement[]{new StackTraceElement("A", "b", "C.java", 1)});
        shared.fillInStackTrace();

        assertAll(
                () -> assertThat(CancelledException.shared()).isSameAs(shared),
                () -> assertThat(shared).hasMessage("operation cancelled"),
                () -> assertThat(shared.getStackTrace()).isEmpty(),
                () -> assertThat(shared.getSuppressed()).isEmpty(),
                () -> assertThat(shared.getCause()).isNull(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> shared.initCause(new IllegalStateException("cause")))
                        .withMessageContaining("Can't overwrite cause"));
    }

    @Test
    @DisplayName("a subclass may request a writable stack while suppression stays disabled")
    void subclassMayRequestWritableStack() {
        final TestCancelled writable = new TestCancelled("superseded", true);
        writable.addSuppressed(new IllegalStateException("ignored"));

        assertAll(
                () -> assertThat(writable).hasMessage("superseded"),
                () -> assertThat(writable.getStackTrace()).isNotEmpty(),
                () -> assertThat(writable.getSuppressed()).isEmpty(),
                () -> assertThat(writable.getCause()).isNull());
    }

    @Test
    @DisplayName("the protected constructor rejects a null message")
    void rejectsNullMessage() {
        assertThatNullPointerException()
                .isThrownBy(() -> new TestCancelled(null, false))
                .withMessage("message");
    }

    /**
     * Exposes both protected constructor choices for tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestCancelled extends CancelledException {

        /**
         * Serialization version for the test subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a cancellation signal with selectable stack recording.
         *
         * @param message the reason text
         * @param writableStackTrace whether stack frames are recorded
         */
        private TestCancelled(@NotNull final String message, final boolean writableStackTrace) {
            super(message, writableStackTrace);
        }
    }
}
