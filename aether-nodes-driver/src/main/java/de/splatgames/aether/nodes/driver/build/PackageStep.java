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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.util.SortedMap;

/**
 * Packages the outputs committed by successful compile jobs in one build.
 *
 * <p>The step runs once after every compile job is joined and only when the build has no error and is not
 * cancelled. The
 * map is unmodifiable and sorted by output path; every byte array is a copy the implementation may retain. Throwing is
 * reported as {@code AN0859}, which shows the exception's class and message: word the message for the user and keep
 * data that must not be shown out of it. A step is called for one build at a time but implementations are thread-safe
 * for reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Job.Package
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface PackageStep {

    /**
     * Produces package outputs from all committed compile outputs.
     *
     * @param context active package-job context
     * @param committedOutputs immutable path-ordered compile outputs with owned arrays
     * @throws Exception if packaging cannot complete; the driver reports {@code AN0859}
     */
    @Blocking
    void run(@NotNull final JobContext context,
            @NotNull final SortedMap<OutputPath, byte[]> committedOutputs) throws Exception;
}
