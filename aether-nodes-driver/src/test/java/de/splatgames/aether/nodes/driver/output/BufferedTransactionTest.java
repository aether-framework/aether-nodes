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

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies transaction-owned bytes, strict text encoding, kinds, and terminal states.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BufferedTransactionTest {

    @Test
    @DisplayName("write copies bytes and unwritten kinds default to OTHER")
    void copiesBytesAndDefaultsKinds() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath path = OutputPath.of("a.txt");
        final byte[] bytes = {1, 2};
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(path, bytes);
            bytes[0] = 9;
            transaction.commit();
        }
        assertAll(
                () -> assertThat(target.contents().get(path)).containsExactly(1, 2),
                () -> assertThat(target.kinds()).containsEntry(path, OutputKind.OTHER));
    }

    @Test
    @DisplayName("kind requires a written path and the last classification wins")
    void recordsKinds() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath path = OutputPath.of("a");
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> transaction.kind(path, OutputKind.CLASS))
                    .withMessage("output path a was not written by job job");
            transaction.write(path, new byte[]{1});
            transaction.kind(path, OutputKind.CLASS);
            transaction.kind(path, OutputKind.RESOURCE);
            transaction.commit();
        }
        assertThat(target.kinds()).containsEntry(path, OutputKind.RESOURCE);
    }

    @Test
    @DisplayName("writeString emits strict UTF-8 and rejects an unpaired surrogate")
    void writesStrictUtf8() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath valid = OutputPath.of("valid.txt");
        final OutputPath invalid = OutputPath.of("invalid.txt");
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.writeString(valid, "é");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> transaction.writeString(invalid, "a\uD800"))
                    .withMessage("text for output path invalid.txt contains an unpaired surrogate");
            transaction.commit();
        }
        assertThat(target.contents().get(valid)).containsExactly("é".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("duplicate writes are rejected before commit")
    void rejectsDuplicateWrite() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputPath path = OutputPath.of("a");
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(path, new byte[]{1});
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> transaction.write(path, new byte[]{2}))
                    .withMessage("output path a was already written by job job");
        }
    }

    @Test
    @DisplayName("commit is terminal while close remains idempotent")
    void enforcesTerminalState() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputTarget.Transaction transaction = target.begin("job");
        final OutputPath path = OutputPath.of("a");
        transaction.write(path, new byte[]{1});
        transaction.commit();
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(transaction::commit),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> transaction.write(path, new byte[]{2})));
        transaction.close();
        transaction.close();
    }

    @Test
    @DisplayName("finish prevents repeated finish, new transactions, and pending commits")
    void enforcesTargetFinishState() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputTarget.Transaction pending = target.begin("pending");
        pending.write(OutputPath.of("a"), new byte[]{1});
        target.finish();
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(target::finish)
                        .withMessage("output target is finished"),
                () -> assertThatIllegalStateException().isThrownBy(() -> target.begin("later"))
                        .withMessage("output target is finished"),
                () -> assertThatIllegalStateException().isThrownBy(pending::commit)
                        .withMessage("output target is finished"));
        pending.close();
        target.close();
        target.close();
    }

    @Test
    @DisplayName("a target closed before commit rejects the transaction commit")
    void rejectsCommitAfterTargetClose() {
        final MemoryOutputTarget target = OutputTarget.memory();
        final OutputTarget.Transaction transaction = target.begin("job");
        transaction.write(OutputPath.of("a"), new byte[]{1});
        target.close();
        assertThatIllegalStateException().isThrownBy(transaction::commit)
                .withMessage("output target is closed");
        transaction.close();
    }
}
