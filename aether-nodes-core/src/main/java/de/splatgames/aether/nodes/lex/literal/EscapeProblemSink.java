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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Receives malformed escape ranges synchronously while one literal is decoded.
 *
 * <p>Reports arrive on the decoding thread in ascending, non-overlapping order. An implementation may translate them to
 * language-specific diagnostics, collect them, or throw an unchecked exception to abort decoding.
 *
 * <h2>Thread safety</h2>
 * Implementations determine their own thread safety. Each decode call invokes the sink only on its calling thread, but
 * concurrent decode calls can invoke the same sink concurrently; stateful implementations synchronize when needed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Escapes#decode(String, int, int, EscapeSyntax, EscapeProblemSink)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface EscapeProblemSink {

    /**
     * Reports one malformed escape range.
     *
     * <p>For a decode range {@code [decodeStart, decodeEnd)}, the arguments satisfy
     * {@code decodeStart <= start < end <= decodeEnd}. The input character at {@code start} is the configured escape
     * character. Calls are synchronous and ordered; an unchecked exception thrown by the implementation propagates out
     * of decoding after all earlier reports have been delivered.
     *
     * @param start the absolute inclusive UTF-16 start offset of the malformed escape
     * @param end the absolute exclusive UTF-16 end offset of the malformed escape
     * @param problem the problem classification
     */
    void report(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                @NotNull final EscapeProblem problem);
}
