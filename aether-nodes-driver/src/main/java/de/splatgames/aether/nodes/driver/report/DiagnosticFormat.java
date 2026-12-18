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

package de.splatgames.aether.nodes.driver.report;

/**
 * Selects the representation used for compiler diagnostics.
 *
 * <p>Constants are immutable and thread-safe. Additional formats may be added in later releases, so a switch over the
 * enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum DiagnosticFormat {

    /**
     * Selects a rustc-style, contextual human-readable rendering.
     */
    HUMAN,

    /**
     * Selects one concise line per diagnostic.
     */
    SHORT,

    /**
     * Selects the framework's raw diagnostic debug representation.
     */
    RAW,

    /**
     * Selects one JSON object per diagnostic using JSON Lines framing.
     */
    JSON,

    /**
     * Selects one SARIF 2.1.0 log containing all diagnostics.
     */
    SARIF
}
