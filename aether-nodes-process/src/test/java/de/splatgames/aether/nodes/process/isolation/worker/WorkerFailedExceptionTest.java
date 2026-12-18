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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker-failure exception state and serialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerFailedExceptionTest {

    @Test
    @DisplayName("the exception message, accessors, and ordinary stack trace retain the failure")
    void retainsFailureState() {
        final WorkerFailedException exception = new WorkerFailedException(
                WorkerFailure.EXITED, "the worker exited with code 0", "tail");
        assertAll(
                () -> assertThat(exception).hasMessage(
                        "worker process exited: the worker exited with code 0"),
                () -> assertThat(exception.failure()).isSameAs(WorkerFailure.EXITED),
                () -> assertThat(exception.detail()).isEqualTo("the worker exited with code 0"),
                () -> assertThat(exception.stderrTail()).isEqualTo("tail"),
                () -> assertThat(exception.getStackTrace()).isNotEmpty());
    }

    @Test
    @DisplayName("the exception rejects null state")
    void rejectsNullState() {
        org.junit.jupiter.api.Assertions.assertAll(
                () -> org.assertj.core.api.Assertions.assertThatNullPointerException()
                        .isThrownBy(() -> new WorkerFailedException(null, "detail", ""))
                        .withMessage("failure"),
                () -> org.assertj.core.api.Assertions.assertThatNullPointerException()
                        .isThrownBy(() -> new WorkerFailedException(WorkerFailure.EXITED, null, ""))
                        .withMessage("detail"),
                () -> org.assertj.core.api.Assertions.assertThatNullPointerException()
                        .isThrownBy(() -> new WorkerFailedException(WorkerFailure.EXITED, "detail", null))
                        .withMessage("stderrTail"));
    }

    @Test
    @DisplayName("Java serialization retains the classified failure, detail, and stderr tail")
    void serializesState() throws Exception {
        final WorkerFailedException original = new WorkerFailedException(
                WorkerFailure.CRASHED, "fatal error", "last line");
        final byte[] bytes;
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                ObjectOutputStream output = new ObjectOutputStream(buffer)) {
            output.writeObject(original);
            output.flush();
            bytes = buffer.toByteArray();
        }
        final WorkerFailedException restored;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            restored = (WorkerFailedException) input.readObject();
        }
        assertAll(
                () -> assertThat(restored.failure()).isSameAs(WorkerFailure.CRASHED),
                () -> assertThat(restored.detail()).isEqualTo("fatal error"),
                () -> assertThat(restored.stderrTail()).isEqualTo("last line"));
    }
}
