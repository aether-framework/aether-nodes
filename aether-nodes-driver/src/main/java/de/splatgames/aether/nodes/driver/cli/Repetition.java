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

package de.splatgames.aether.nodes.driver.cli;

/**
 * Defines how parsing retains repeated occurrences of one option key.
 *
 * <p>Constants are immutable and thread-safe. The set of repetition policies is closed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Repetition {

    /**
     * Retains every occurrence for provenance while selecting the final occurrence as effective.
     */
    LAST_WINS,

    /**
     * Retains all occurrences as an ordered value list.
     */
    APPEND,

    /**
     * Retains the first occurrence and reports {@code AN0803} for every later occurrence.
     */
    ERROR
}
