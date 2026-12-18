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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Contributes integration-specific fields to every action key of one build.
 *
 * <p>The driver invokes a contributor exactly once per build, before planning, on the build's calling thread. It passes
 * the parsed options and an open writer. Every field written becomes part of every action key in the build. Typical
 * fields identify a target triple or external toolchain. A contributor must produce identical records for equal inputs.
 * Absolute paths, current times, host names, and user names must not be written because they prevent cache sharing and
 * reproducible keys. Contributor field names share a namespace with driver-owned fields, so integrations should prefix
 * them with a stable integration name.
 *
 * <p>An exception fails the build and is reported by the driver as an internal error. Implementations are callbacks
 * confined to the calling thread; the interface provides no thread-safety guarantee for contributor state.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=contributeKeyMaterial :
 * final KeyContributor contributor = (options, key) ->
 *         key.put("example/target-triple", "x86_64-unknown-linux-gnu");
 * final KeyWriter key = KeyWriter.start("example/compile/v1");
 * contributor.contribute(OptionSet.standard().defaults(), key);
 * return key.finish().digest().toHex();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeyWriter
 */
@FunctionalInterface
public interface KeyContributor {

    /**
     * Writes deterministic integration-specific key material.
     *
     * @param options parsed options for the build
     * @param key open writer shared with the driver's own key fields
     * @throws NullPointerException if {@code options} or {@code key} is {@code null} when invoked by a caller
     * @throws Exception if integration-specific key material cannot be obtained
     */
    @Blocking
    void contribute(@NotNull final ParsedOptions options, @NotNull final KeyWriter key) throws Exception;
}
