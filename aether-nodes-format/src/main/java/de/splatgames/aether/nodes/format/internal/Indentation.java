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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.PrintOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.util.Objects;

/**
 * Represents rendered indentation with four counters that derive in constant time.
 *
 * <p>The root is always rendered as spaces. In tab mode, pending align operations become tabs when a later indent is
 * applied; align operations after the last indent remain spaces. Rendering is deferred until a line actually retains
 * its indentation, avoiding a cached string at every nesting depth.
 *
 * @param root the caller-owned root spaces
 * @param tabs the indentation tabs
 * @param spaces the trailing spaces
 * @param pendingAligns the align operations since the last indent in tab mode
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record Indentation(int root, long tabs, long spaces, long pendingAligns) {

    /**
     * Chunk of spaces used for allocation-free append loops.
     */
    @NotNull
    private static final String SPACE_CHUNK = "                                                                ";

    /**
     * Chunk of tabs used for allocation-free append loops.
     */
    @NotNull
    private static final String TAB_CHUNK = "\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t"
            + "\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t";

    /**
     * Validates non-negative indentation counters.
     *
     * @throws IllegalArgumentException if any component is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Indentation {
        if (root < 0 || tabs < 0 || spaces < 0 || pendingAligns < 0) {
            throw new IllegalArgumentException("indentation counters must not be negative");
        }
    }

    /**
     * Creates indentation rooted at the caller's current display column.
     *
     * @param startIndent the caller-owned root spaces
     * @return root indentation without document-owned indentation
     * @throws IllegalArgumentException if {@code startIndent} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Indentation root(final int startIndent) {
        return new Indentation(startIndent, 0L, 0L, 0L);
    }

    /**
     * Adds one indentation level according to the configured tab mode.
     *
     * @param options the immutable printer options
     * @return a newly derived indentation
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Indentation indent(@NotNull final PrintOptions options) {
        Objects.requireNonNull(options, "options");
        if (options.useTabs()) {
            return new Indentation(this.root, this.tabs + this.pendingAligns + 1L, 0L, 0L);
        }
        return new Indentation(this.root, 0L, this.spaces + options.indentWidth(), 0L);
    }

    /**
     * Adds fixed alignment spaces and remembers one pending align in tab mode.
     *
     * @param count the alignment spaces in {@code [1, 1000]}
     * @param options the immutable printer options
     * @return a newly derived indentation
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalArgumentException if {@code count} is outside {@code [1, 1000]}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public Indentation align(@Range(from = 1, to = 1_000) final int count,
                             @NotNull final PrintOptions options) {
        Objects.requireNonNull(options, "options");
        if (count < 1 || count > 1_000) {
            throw new IllegalArgumentException("spaces must be in [1, 1000]: " + count);
        }
        if (options.useTabs()) {
            return new Indentation(this.root, this.tabs, this.spaces + count, this.pendingAligns + 1L);
        }
        return new Indentation(this.root, 0L, this.spaces + count, 0L);
    }

    /**
     * Returns the display width of the rendered indentation.
     *
     * @param tabWidth the width charged for each tab in {@code [1, 16]}
     * @return root spaces plus tab columns plus trailing spaces
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public long width(@Range(from = 1, to = 16) final int tabWidth) {
        if (tabWidth < 1 || tabWidth > 16) {
            throw new IllegalArgumentException("tabWidth must be in [1, 16]: " + tabWidth);
        }
        return this.root + this.tabs * tabWidth + this.spaces;
    }

    /**
     * Returns the number of UTF-16 units emitted by this indentation.
     *
     * @return root spaces plus tab characters plus trailing spaces
     */
    @Contract(pure = true)
    public long length() {
        return this.root + this.tabs + this.spaces;
    }

    /**
     * Appends root spaces, tabs, and trailing spaces in bounded chunks.
     *
     * @param out the destination
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IOException if the destination rejects an append
     */
    public void appendTo(@NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(out, "out");
        appendRepeated(out, SPACE_CHUNK, this.root);
        appendRepeated(out, TAB_CHUNK, this.tabs);
        appendRepeated(out, SPACE_CHUNK, this.spaces);
    }

    /**
     * Appends a repeated-character chunk without materializing the full indentation.
     *
     * @param out the destination
     * @param chunk a non-empty chunk containing one repeated character
     * @param count the total number of characters to append
     * @throws IOException if the destination rejects an append
     */
    private static void appendRepeated(@NotNull final Appendable out, @NotNull final String chunk,
                                       final long count) throws IOException {
        long remaining = count;
        while (remaining >= chunk.length()) {
            out.append(chunk);
            remaining -= chunk.length();
        }
        if (remaining > 0L) {
            out.append(chunk, 0, (int) remaining);
        }
    }
}
