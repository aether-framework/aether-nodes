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

package de.splatgames.aether.nodes.diagnostic.code;

/**
 * Selects the wire grammar used by a diagnostic code space.
 *
 * <p>The enum is immutable, thread-safe and frozen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpace
 */
public enum CodeForm {

    /**
     * Uses a two-to-four-letter prefix and four ASCII digits, such as {@code MC2004}.
     */
    NUMERIC,

    /**
     * Uses a lower-case namespace and upper-case identifier, such as {@code net-kit:BAD_PORT}.
     */
    IDENTIFIER
}
