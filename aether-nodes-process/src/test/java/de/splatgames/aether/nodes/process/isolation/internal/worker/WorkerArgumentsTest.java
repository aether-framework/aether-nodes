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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict worker command-line argument parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerArgumentsTest {

    @Test
    void suppliesDefaultsAndParsesBounds() {
        assertAll(
                () -> assertThat(WorkerArguments.parse(new String[0]))
                        .isEqualTo(new WorkerArguments(67_108_864L, 67_108_864)),
                () -> assertThat(WorkerArguments.parse(new String[]{"--eval-stack=65536"}).evaluationStackBytes())
                        .isEqualTo(65_536L),
                () -> assertThat(WorkerArguments.parse(new String[]{"--eval-stack=17179869184"})
                        .evaluationStackBytes()).isEqualTo(17_179_869_184L),
                () -> assertThat(WorkerArguments.parse(new String[]{"--max-frame=1024"}).maxFrameBytes())
                        .isEqualTo(1_024),
                () -> assertThat(WorkerArguments.parse(new String[]{"--max-frame=2147483647"}).maxFrameBytes())
                        .isEqualTo(Integer.MAX_VALUE));
    }

    @Test
    void rejectsMalformedOutOfRangeDuplicateAndUnknownArguments() {
        final String[] invalid = {
            "--eval-stack=65535",
            "--eval-stack=17179869185",
            "--eval-stack=+65536",
            "--eval-stack=",
            "--eval-stack=1_000",
            "--max-frame=1023",
            "--max-frame=2147483648",
            "--foo"
        };
        for (final String argument : invalid) {
            assertThatIllegalArgumentException()
                    .as(argument)
                    .isThrownBy(() -> WorkerArguments.parse(new String[]{argument}))
                    .withMessageContaining(argument);
        }
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> WorkerArguments.parse(new String[]{
                    "--eval-stack=65536", "--eval-stack=65536"
                })),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> WorkerArguments.parse(new String[]{
                    "--max-frame=1024", "--max-frame=1024"
                })),
                () -> assertThatNullPointerException().isThrownBy(() -> WorkerArguments.parse(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> WorkerArguments.parse(new String[]{null})));
    }
}
