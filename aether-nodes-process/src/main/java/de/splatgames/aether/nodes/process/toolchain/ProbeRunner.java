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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import org.jetbrains.annotations.NotNull;

/**
 * Runs one bounded discovery command through either the real process layer or a test seam.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
interface ProbeRunner {

    /**
     * Runs one complete probe and returns its stable outcome subset.
     *
     * @param command immutable command
     * @param limits per-run limits
     * @param cancellation cancellation token passed through to execution
     * @return settled probe result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    ProbeRun run(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Cancellation cancellation);
}
