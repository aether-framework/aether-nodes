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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Launches a keyed worker and records that its serving call returned.
 *
 * <p>The registered fixture task can leave a non-daemon thread behind. The marker written after serving proves that a
 * caller-owned main retains lifecycle control instead of being halted by the shared serving implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReturningTaskRegistryMain {

    /**
     * System-property key that supplies the marker file path.
     */
    public static final String MARKER_PROPERTY = "aether.nodes.process.isolation.returnMarker";

    /**
     * Stable registry key for the fixture task.
     */
    public static final String TASK_KEY = "fixture";

    /**
     * Prevents construction of the child-JVM entry-point fixture.
     */
    private ReturningTaskRegistryMain() {
    }

    /**
     * Serves the keyed fixture task and records completion after the serving call returns.
     *
     * @param arguments worker resource arguments
     * @throws IOException if writing the return marker fails
     * @throws NullPointerException if the return-marker property is absent
     * @throws IllegalArgumentException if a worker argument is invalid
     * @throws IllegalStateException if process stdio was already claimed
     */
    public static void main(@NotNull final String @NotNull [] arguments) throws IOException {
        final String marker = Objects.requireNonNull(
                System.getProperty(MARKER_PROPERTY),
                "return marker property");
        WorkerMain.serve(TaskRegistry.builder()
                .add(TASK_KEY, Tasks.FixtureTask::new)
                .build(), arguments);
        Files.writeString(Path.of(marker), "returned", StandardCharsets.UTF_8);
    }
}
