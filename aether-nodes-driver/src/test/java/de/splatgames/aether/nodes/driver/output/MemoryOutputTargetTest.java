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

package de.splatgames.aether.nodes.driver.output;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies in-memory commits, snapshots, finish, close, and target lifecycle failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoryOutputTargetTest {

    @Test
    @DisplayName("commits are sorted and snapshots deep-copy arrays")
    void exposesCommittedSnapshots() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath a = OutputPath.of("a");
        final OutputPath b = OutputPath.of("b");
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(b, new byte[]{2});
            transaction.write(a, new byte[]{1});
            transaction.kind(a, OutputKind.CLASS);
            final CommitReport report = transaction.commit();
            assertThat(report.written()).containsExactly(a, b);
        }
        final byte[] snapshot = target.contents().get(a);
        snapshot[0] = 9;
        assertAll(
                () -> assertThat(target.contents().get(a)).containsExactly(1),
                () -> assertThat(target.kinds()).containsEntry(a, OutputKind.CLASS),
                () -> assertThat(target.toString()).isEqualTo("MemoryOutputTarget[outputs=2]"));
    }

    @Test
    @DisplayName("finish is empty and snapshots remain readable after close")
    void finishesAndCloses() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath path = OutputPath.of("a");
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(path, new byte[]{1});
            transaction.commit();
        }
        final CleanupReport cleanup = target.finish();
        target.close();
        target.close();
        assertAll(
                () -> assertThat(cleanup.removed()).isEmpty(),
                () -> assertThat(cleanup.problems().isEmpty()).isTrue(),
                () -> assertThat(target.contents()).containsKey(path),
                () -> assertThatIllegalStateException().isThrownBy(() -> target.begin("later")),
                () -> assertThatIllegalStateException().isThrownBy(target::finish));
    }

    @Test
    @DisplayName("begin validates the job id")
    void validatesJobId() {
        final MemoryOutputTarget target = OutputTarget.memory();
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> target.begin(null))
                        .withMessage("jobId"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> target.begin(""))
                        .withMessage("jobId must not be empty"));
    }
}
