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
 * Guards one recursive grammar level and reports whether the parser skipped an over-deep group.
 *
 * <p>A live scope increases {@link Parser#depth()} until closed. An overflowed scope increases no live depth: the
 * parser has already recorded {@code AN0202}, wrapped the offending balanced group or token in one error node and
 * positioned
 * the cursor after it. A grammar must not recurse when {@link #overflowed()} is true.
 *
 * <p>Close is idempotent. Live scopes close in last-in-first-out order; a scope removed by checkpoint rewind may close
 * silently afterward. Overflowed scopes require no parser cleanup.
 *
 * <h2>Usage</h2>
 * Recursive descent proceeds only when the returned scope remains live:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=nestingGuard :
 * final ParseResult<String> result = Parsing.parse(
 *         tokens, options, Diagnostics.create(), parser -> parser, parser -> {
 *             try (NestingScope outer = parser.nest()) {
 *                 parser.bump();
 *                 try (NestingScope nested = parser.nest()) {
 *                     if (!nested.overflowed()) {
 *                         parser.bump();
 *                     }
 *                 }
 *             }
 *             while (!parser.atEof()) {
 *                 parser.bump();
 *             }
 *             return "done";
 *         });
 * return result.status();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, single-use handles confined to their owning parser's thread. Equality is identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#nest()
 */
public final class NestingScope implements AutoCloseable {

    /**
     * Owning parser whose live nesting depth may need decrementing.
     */
    @NotNull
    private final Parser parser;

    /**
     * One-based depth established by a live scope, or minus one after overflow.
     */
    private final int depth;

    /**
     * Whether the configured depth limit was exceeded.
     */
    private final boolean overflowed;

    /**
     * Whether a successful close already occurred.
     */
    private boolean closed;

    /**
     * Creates one live or overflowed nesting handle.
     *
     * @param parser the owning parser
     * @param depth the established live depth, or minus one for overflow
     * @param overflowed whether the parser skipped the offending input
     */
    NestingScope(@NotNull final Parser parser, final int depth, final boolean overflowed) {
        this.parser = parser;
        this.depth = depth;
        this.overflowed = overflowed;
    }

    /**
     * Reports whether the parser handled a nesting overflow instead of opening a live level.
     *
     * @return {@code true} when the grammar must not recurse
     */
    @Contract(pure = true)
    public boolean overflowed() {
        return this.overflowed;
    }

    /**
     * Decrements the live parser depth when this scope established one.
     *
     * @throws IllegalStateException if another live nesting scope is nested inside this one
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        if (!this.overflowed) {
            this.parser.closeNestingScope(this.depth);
        }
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
     * @return {@code NestingScope[overflowed]} or a depth with {@code open} or {@code closed}
     */
    @NotNull
    @Override
    public String toString() {
        if (this.overflowed) {
            return "NestingScope[overflowed]";
        }
        return "NestingScope[depth=" + this.depth + ", " + (this.closed ? "closed" : "open") + "]";
    }
}
