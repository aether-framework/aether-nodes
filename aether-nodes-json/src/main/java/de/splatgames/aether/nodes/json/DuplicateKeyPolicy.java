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

package de.splatgames.aether.nodes.json;

/**
 * Selects how a JSON reader handles repeated decoded member names.
 *
 * <p>Additional policies may be added in later releases, so source-compatible switches require a {@code default}
 * branch. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonLimits#withDuplicateKeys(DuplicateKeyPolicy)
 */
public enum DuplicateKeyPolicy {

    /**
     * Reports {@code AN0924} at the second occurrence and stops reading.
     */
    REJECT,

    /**
     * Keeps the first occurrence's insertion position and the last occurrence's value.
     */
    LAST_WINS
}
