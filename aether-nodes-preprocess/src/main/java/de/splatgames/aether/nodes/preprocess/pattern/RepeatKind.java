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

package de.splatgames.aether.nodes.preprocess.pattern;

import org.jetbrains.annotations.ApiStatus;

/**
 * Selects the closed set of repetition cardinalities supported by pattern matchers.
 *
 * <p>The constant set is frozen. Every kind is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MatcherNode.Repeat
 */
@ApiStatus.Experimental
public enum RepeatKind {

    /**
     * Accepts an empty sequence or any positive number of iterations.
     */
    ZERO_OR_MORE,

    /**
     * Requires one or more iterations.
     */
    ONE_OR_MORE,

    /**
     * Accepts no iteration or exactly one iteration.
     */
    ZERO_OR_ONE
}
