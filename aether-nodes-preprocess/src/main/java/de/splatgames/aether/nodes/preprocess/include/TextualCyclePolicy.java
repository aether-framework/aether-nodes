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

package de.splatgames.aether.nodes.preprocess.include;

/**
 * Selects how textual includes handle a request for an active resource.
 *
 * <p>The set of constants is closed forever, so exhaustive switches are safe. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum TextualCyclePolicy {

    /**
     * Reports active-stack re-entry as an error unless a guard or once marker suppresses the include first.
     */
    ERROR_ON_ACTIVE_STACK,

    /**
     * Allows active-stack re-entry and relies only on the include-depth limit to stop recursion.
     */
    DEPTH_LIMITED
}
