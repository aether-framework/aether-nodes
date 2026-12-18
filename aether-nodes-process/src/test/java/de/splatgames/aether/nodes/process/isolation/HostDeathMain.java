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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/**
 * Runs a pid-file task so a parent test can forcibly terminate this host process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostDeathMain {

    /**
     * Prevents fixture construction.
     */
    private HostDeathMain() {
    }

    /**
     * Starts a worker that publishes its pid and then ignores cancellation.
     *
     * @param arguments one pid-file path
     * @throws IllegalArgumentException if no exact path argument is supplied
     */
    public static void main(@NotNull final String @NotNull [] arguments) {
        if (arguments.length != 1) {
            throw new IllegalArgumentException("expected one pid-file path");
        }
        final IsolationLimits limits = IsolationLimits.defaults().withWallTime(Duration.ofSeconds(30));
        Isolation.run(
                HostTasks.PidFileTask.class,
                arguments[0],
                limits,
                TaskOptions.defaults().withDeadline(Duration.ofSeconds(30)),
                SourceMap.create(),
                Cancellation.none());
    }
}
