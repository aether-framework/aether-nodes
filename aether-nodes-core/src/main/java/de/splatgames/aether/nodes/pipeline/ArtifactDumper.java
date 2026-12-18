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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Writes a phase artifact to a caller-provided character destination.
 *
 * <p>The pipeline invokes a dumper only after its phase function succeeds and only when
 * {@link RunOptions#withDumpAfter(String, Appendable)} requested that phase. The dumper does not close the destination.
 * Any throwable other than {@link VirtualMachineError} becomes {@link PipelineCodes#DUMP_FAILED}, and execution
 * continues.
 *
 * <h2>Thread safety</h2>
 * A phase descriptor may be shared by concurrent runs, so its dumper is stateless or provides its own thread safety.
 *
 * @param <T> artifact type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Phase#withDumper(ArtifactDumper)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ArtifactDumper<T> {

    /**
     * Appends one complete artifact representation without closing the destination.
     *
     * @param artifact the successfully produced artifact
     * @param out the character destination selected for this run
     * @throws IOException if the destination rejects output
     */
    void dump(@NotNull final T artifact, @NotNull final Appendable out) throws IOException;
}
