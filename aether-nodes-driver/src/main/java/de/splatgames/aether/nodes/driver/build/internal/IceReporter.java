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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * Writes an optional detailed report for one internal compiler error.
 *
 * <p>The build engine invokes the callback on the joiner thread. Returning a path attaches it to {@code AN0850};
 * returning {@code null} or throwing records that a report could not be written. Implementations need no
 * synchronization
 * for one build but are thread-safe when shared between builds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
@ApiStatus.Internal
public interface IceReporter {

    /**
     * Writes a report for one failed unit or job.
     *
     * @param subject unit wire id or non-compile job id
     * @param failure unexpected failure
     * @return written report path, or {@code null} when no report was written
     * @throws Exception if report creation fails; the engine records the failure without propagating it
     */
    @Nullable
    Path report(@NotNull final String subject, @NotNull final Throwable failure) throws Exception;
}
