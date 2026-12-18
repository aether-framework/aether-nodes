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
package de.splatgames.aether.nodes.lsp;

import org.jetbrains.annotations.Range;

/**
 * Selects the importance of a message sent to an LSP client.
 *
 * <p>Later protocol releases may add constants. LSP 3.18, for example, defines {@code Debug = 5}, which a server may
 * send only to clients that understand it. Switches over the constants therefore require a {@code default} branch when
 * they must remain source-compatible. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum MessageType {

    /**
     * A user-visible error.
     */
    ERROR(1),

    /**
     * A user-visible warning.
     */
    WARNING(2),

    /**
     * Informational output.
     */
    INFO(3),

    /**
     * Log-only output.
     */
    LOG(4);

    /**
     * Numeric LSP representation.
     */
    private final int wire;

    /**
     * Creates one message importance.
     *
     * @param wire numeric LSP representation
     */
    MessageType(@Range(from = 1, to = 4) final int wire) {
        this.wire = wire;
    }

    /**
     * Returns the numeric LSP representation.
     *
     * @return a value from {@code 1} through {@code 4}
     */
    @Range(from = 1, to = 4)
    public int wire() {
        return this.wire;
    }
}
