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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Names capabilities established by executable feature probes.
 *
 * <p>Each value denotes a framework-defined probe, not a claim derived solely from a version number. The enum is open
 * for additional probes in later releases; exhaustive switches use a {@code default} branch. Identifiers returned by
 * {@link #id()} are stable lower-case strings. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolchainProbe#supports(ToolInstallation, ToolFeature)
 */
public enum ToolFeature {

    /**
     * Proves that a compiler accepts SARIF diagnostics through clang's {@code -fdiagnostics-format=sarif} or GCC's
     * {@code -fdiagnostics-format=sarif-stderr} option.
     */
    SARIF_DIAGNOSTICS("sarif-diagnostics"),

    /**
     * Proves that GCC accepts {@code -fdiagnostics-format=json}.
     */
    GCC_JSON_DIAGNOSTICS("gcc-json-diagnostics"),

    /**
     * Proves that a tool recognises {@code --rsp-quoting=posix} for response-file tokenisation.
     */
    RSP_QUOTING("rsp-quoting"),

    /**
     * Proves that a compiler or LLVM backend can target {@code wasm32}, or identifies the WebAssembly linker.
     */
    WASM32_TARGET("wasm32-target"),

    /**
     * Proves that an LLVM tool accepts textual IR containing modern {@code #dbg_value} debug records.
     */
    DEBUG_RECORDS("debug-records");

    /**
     * Stable serialisable identifier.
     */
    @NotNull
    private final String id;

    /**
     * Associates a stable identifier with one probe.
     *
     * @param id lower-case stable identifier
     */
    ToolFeature(@NotNull final String id) {
        this.id = id;
    }

    /**
     * Returns the stable lower-case identifier used in installation text forms.
     *
     * @return the stable identifier
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.id;
    }
}
