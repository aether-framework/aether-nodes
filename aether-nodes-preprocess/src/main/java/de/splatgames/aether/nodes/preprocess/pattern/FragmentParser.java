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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Parses one language-defined fragment from a bounded token-input window.
 *
 * <p>The supplied window begins at the fragment start and ends with a synthetic EOF at the enclosing delimiter or
 * pattern-input boundary. Implementations return the number of significant tokens consumed, {@code 0} for no progress,
 * or {@link Fragment#NO_MATCH}. Exceptions from an implementation propagate unchanged.
 *
 * <p>Implementations may be called concurrently by a thread-safe {@link PatternMacro}; they determine their own thread
 * safety and must poll the supplied cancellation token during proportional work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fragment#of(String, FragmentParser)
 */
@ApiStatus.Experimental
@FunctionalInterface
public interface FragmentParser {

    /**
     * Parses from the start of one bounded token window.
     *
     * @param window the token window ending in a synthetic EOF
     * @param cancellation the cancellation token for parser work
     * @return the significant-token count consumed, {@code 0}, or {@link Fragment#NO_MATCH}
     * @throws NullPointerException if an implementation rejects a null argument supplied outside the framework
     */
    @ApiStatus.OverrideOnly
    int parse(@NotNull final TokenInput window, @NotNull final Cancellation cancellation);
}
