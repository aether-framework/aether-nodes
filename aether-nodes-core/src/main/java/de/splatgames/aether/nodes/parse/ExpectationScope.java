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

package de.splatgames.aether.nodes.parse;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Delimits one parser expectation label with deterministic last-in-first-out cleanup.
 *
 * <p>Instances are created only by {@link Parser#expecting(String)}. While the cursor remains at the position where the
 * innermost live scope opened, expectation-producing probes keep their answers and fuel costs but record nothing.
 * Moving
 * to another position resumes recording. A second close does nothing; closing a still-live scope out of order raises
 * {@link IllegalStateException}. Rewinding a checkpoint that enclosed the scope removes it from parser state, after
 * which closing it also does nothing.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, single-use handles confined to their owning parser's thread. Equality is identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#expecting(String)
 */
public final class ExpectationScope implements AutoCloseable {

    /**
     * Owning parser whose expectation-scope stack was changed.
     */
    @NotNull
    private final Parser parser;

    /**
     * One-based stack depth established by this scope.
     */
    private final int depth;

    /**
     * Whether a successful close already occurred.
     */
    private boolean closed;

    /**
     * Creates a handle for one completed expectation-scope push.
     *
     * @param parser the owning parser
     * @param depth the one-based depth after the push
     */
    ExpectationScope(@NotNull final Parser parser, final int depth) {
        this.parser = parser;
        this.depth = depth;
    }

    /**
     * Removes the expectation scope when it remains live.
     *
     * @throws IllegalStateException if another live expectation scope is nested inside or the parser was finished
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.parser.closeExpectationScope(this.depth, this);
        this.closed = true;
    }

    /**
     * Reports whether {@link #close()} completed successfully.
     *
     * @return {@code true} after the first successful close
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return this.closed;
    }

    /**
     * Returns a bounded lifecycle summary.
     *
     * @return a depth and either {@code open} or {@code closed}
     */
    @NotNull
    @Override
    public String toString() {
        return "ExpectationScope[depth=" + this.depth + ", " + (this.closed ? "closed" : "open") + "]";
    }
}
