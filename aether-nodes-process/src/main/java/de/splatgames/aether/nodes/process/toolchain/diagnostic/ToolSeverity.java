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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.jetbrains.annotations.Contract;

/**
 * Classifies the meaning and failure effect of one external-tool message.
 *
 * <p>The set is open to additional tool severities in later releases. Source-compatible switches therefore include a
 * {@code default} branch. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolDiagnostic
 */
public enum ToolSeverity {

    /**
     * Indicates that the tool stopped at the reported fatal condition.
     */
    FATAL,

    /**
     * Indicates an ordinary error reported by the tool.
     */
    ERROR,

    /**
     * Indicates a condition that did not necessarily stop the tool.
     */
    WARNING,

    /**
     * Indicates supplementary information, including remarks and debug messages.
     */
    NOTE,

    /**
     * Indicates that the tool reported an internal compiler error or its own crash.
     */
    ICE;

    /**
     * Reports whether the severity denotes a failed tool operation.
     *
     * @return {@code true} for {@link #FATAL}, {@link #ERROR}, and {@link #ICE}
     */
    @Contract(pure = true)
    public boolean isFailure() {
        return this == FATAL || this == ERROR || this == ICE;
    }
}
