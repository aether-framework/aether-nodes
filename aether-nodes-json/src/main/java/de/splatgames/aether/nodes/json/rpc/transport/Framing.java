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

package de.splatgames.aether.nodes.json.rpc.transport;

/**
 * Selects the byte framing used by a stream transport.
 *
 * <p>Additional framings may be added in later releases, so a switch over the enum requires a {@code default} branch
 * when it must remain source-compatible. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StreamTransport
 */
public enum Framing {

    /**
     * Uses ASCII headers with a required {@code Content-Length} followed by exactly that many body bytes.
     */
    CONTENT_LENGTH,

    /**
     * Uses one non-empty payload per line and removes the line terminator on receive.
     */
    NEWLINE_DELIMITED
}
