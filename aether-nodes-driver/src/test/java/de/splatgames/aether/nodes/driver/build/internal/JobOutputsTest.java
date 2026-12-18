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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.output.CommitReport;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies output buffering, validation, strict text encoding, and transaction replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JobOutputsTest {

    @Test
    @DisplayName("validates writes and replays copied bytes and kinds")
    void validatesAndReplays() {
        final JobOutputs outputs = new JobOutputs();
        final OutputPath text = OutputPath.of("text.txt");
        final OutputPath binary = OutputPath.of("bytes.bin");
        outputs.writeString(text, "hello");
        outputs.write(binary, new byte[]{1, 2, 3});
        outputs.artifact(binary, OutputKind.RESOURCE);
        final MemoryOutputTarget target = OutputTarget.memory();
        final CommitReport report;
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            outputs.replay(transaction);
            report = transaction.commit();
        }

        assertAll(
                () -> assertThat(report.isSuccess()).isTrue(),
                () -> assertThat(target.contents().get(text))
                        .asString(StandardCharsets.UTF_8).isEqualTo("hello"),
                () -> assertThat(target.contents().get(binary)).containsExactly(1, 2, 3),
                () -> assertThat(target.kinds()).containsEntry(binary, OutputKind.RESOURCE)
                        .containsEntry(text, OutputKind.OTHER),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> outputs.write(text, new byte[0]))
                        .withMessageContaining("already written"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> outputs.artifact(OutputPath.of("missing"), OutputKind.CLASS))
                        .withMessageContaining("was not written"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JobOutputs().writeString(text, "\uD800"))
                        .withMessage("text contains an unpaired surrogate"));
    }
}
