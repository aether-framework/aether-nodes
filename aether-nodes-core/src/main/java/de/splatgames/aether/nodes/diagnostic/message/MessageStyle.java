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

package de.splatgames.aether.nodes.diagnostic.message;

import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;

/**
 * Declares the wording convention verified for messages in a code space.
 *
 * <p>The value is metadata; construction does not inspect message text. Constants may be added in a minor release, so
 * exhaustive switches require a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpace#messageStyle()
 */
public enum MessageStyle {

    /**
     * Requires a lower-case initial unless a placeholder or backtick comes first, and forbids a final period.
     */
    LOWERCASE_NO_PERIOD,

    /**
     * Requires capitalized sentences ending in a period, question mark or exclamation mark.
     */
    SENTENCE,

    /**
     * Leaves wording unchecked.
     */
    UNCHECKED
}
