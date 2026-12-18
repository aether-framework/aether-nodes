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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies worker-failure declaration order and labels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerFailureTest {

    @Test
    @DisplayName("worker failures keep their public order and stable diagnostic labels")
    void keepsOrderAndLabels() {
        assertThat(WorkerFailure.values()).containsExactly(
                WorkerFailure.LAUNCH_FAILED,
                WorkerFailure.CLASS_NOT_FOUND,
                WorkerFailure.START_TIMEOUT,
                WorkerFailure.TASK_LOAD_FAILED,
                WorkerFailure.CRASHED,
                WorkerFailure.EXITED,
                WorkerFailure.KILLED_EXTERNALLY,
                WorkerFailure.UNRESPONSIVE,
                WorkerFailure.PROTOCOL_VIOLATION,
                WorkerFailure.TASK_BUG);
        assertThat(WorkerFailure.values()).extracting(WorkerFailure::label).containsExactly(
                "could not be launched",
                "is missing a class",
                "did not become ready",
                "could not load its task",
                "crashed",
                "exited",
                "was killed externally",
                "stopped responding",
                "violated the protocol",
                "reported a task failure");
    }
}
