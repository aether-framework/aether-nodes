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

package de.splatgames.aether.nodes.driver.output;

/**
 * Classifies a compiler output by the role it serves.
 *
 * <p>Constants are immutable and thread-safe. Additional kinds may be added in later releases, so a switch over the
 * enum
 * requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum OutputKind {

    /**
     * Identifies generated source text.
     */
    SOURCE,

    /**
     * Identifies a JVM class file or an equivalent compiled class artifact.
     */
    CLASS,

    /**
     * Identifies data consumed alongside compiled program artifacts.
     */
    RESOURCE,

    /**
     * Identifies an interface artifact used to decide whether dependants require rebuilding.
     */
    INTERFACE,

    /**
     * Identifies a file that the output target makes owner-executable on POSIX file systems when committed.
     */
    EXECUTABLE,

    /**
     * Identifies an output whose role is defined by a language integration.
     */
    OTHER
}
