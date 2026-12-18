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

package de.splatgames.aether.nodes.wasm.decode.module;

/**
 * Classifies the runtime disposition of a decoded element or data segment.
 *
 * <p>Additional modes may be added if the WebAssembly standard grows, so source-compatible switches require a
 * {@code default} branch. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SegmentMode {
    /**
     * The segment initializes a table or memory during instantiation.
     */
    ACTIVE,
    /**
     * The segment is available to a bulk-memory or table instruction.
     */
    PASSIVE,
    /**
     * The element segment declares references without initialization.
     */
    DECLARATIVE
}
