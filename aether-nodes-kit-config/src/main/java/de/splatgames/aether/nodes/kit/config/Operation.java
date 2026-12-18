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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.value.NullValue;

/**
 * Selects how a configuration definition contributes its value during resolution.
 *
 * <p>Replacing an existing value is represented by a clear followed by a set with consecutive sequence numbers. Values
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Definition
 */
public enum Operation {

    /**
     * Assigns the definition value at its path.
     */
    SET,

    /**
     * Adds the definition value's elements to a list leaf.
     */
    APPEND,

    /**
     * Removes lower-ordered definitions at or below the path.
     *
     * <p>A clear definition carries {@link NullValue#INSTANCE} as its value.
     */
    CLEAR
}
