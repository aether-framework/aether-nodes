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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses and materializes a bounded compact conditional script for differential tests.
 *
 * <p>An optional leading digit {@code 1} through {@code 4} selects the conditional nesting limit; otherwise the
 * default is 512. Recognized letters map to configured C-family conditional forms. Braces create include frames to at
 * most three
 * levels. Unknown characters and unmatched closing braces are ignored, unclosed frames end at input end, and parsing
 * stops after 400 directive letters so arbitrary fuzz input remains bounded.
 *
 * <p>Instances are immutable and thread-safe after parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionalScript {

    /**
     * Maximum number of directive letters retained from one input.
     */
    private static final int MAX_DIRECTIVES = 400;

    /**
     * Maximum nested include depth below the root frame.
     */
    private static final int MAX_INCLUDE_DEPTH = 3;

    /**
     * Stores the selected conditional nesting limit.
     */
    private final int maxConditionalNesting;

    /**
     * Stores the immutable root frame.
     */
    @NotNull
    private final Frame root;

    /**
     * Stores the number of include items in the retained tree.
     */
    private final int includeCount;

    /**
     * Stores a completely parsed script.
     *
     * @param maxConditionalNesting the selected nesting limit
     * @param root the immutable root frame
     * @param includeCount the retained include-item count
     */
    private ConditionalScript(final int maxConditionalNesting,
            @NotNull final Frame root,
            final int includeCount) {
        this.maxConditionalNesting = maxConditionalNesting;
        this.root = root;
        this.includeCount = includeCount;
    }

    /**
     * Parses one bounded compact script.
     *
     * @param text the arbitrary compact input
     * @return a new immutable parsed script
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static ConditionalScript parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        int limit = Predefined.DEFAULT_LIMIT;
        int offset = 0;
        if (!text.isEmpty() && text.charAt(0) >= '1' && text.charAt(0) <= '4') {
            limit = text.charAt(0) - '0';
            offset = 1;
        }

        final MutableFrame mutableRoot = new MutableFrame(0);
        final ArrayDeque<MutableFrame> frames = new ArrayDeque<>();
        frames.addLast(mutableRoot);
        int directives = 0;
        int includes = 0;
        while (offset < text.length() && directives < MAX_DIRECTIVES) {
            final char symbol = text.charAt(offset++);
            if (isDirective(symbol)) {
                frames.getLast().items.add(new Letter(symbol));
                directives++;
            } else if (symbol == '{' && frames.getLast().depth < MAX_INCLUDE_DEPTH) {
                final MutableFrame child = new MutableFrame(frames.getLast().depth + 1);
                frames.getLast().items.add(new MutableInclude(child));
                frames.addLast(child);
                includes++;
            } else if (symbol == '}' && frames.size() > 1) {
                frames.removeLast();
            }
        }
        return new ConditionalScript(limit, freeze(mutableRoot), includes);
    }

    /**
     * Returns the conditional nesting limit selected by the script prefix.
     *
     * @return a value from one through four, or the default 512
     */
    public int maxConditionalNesting() {
        return this.maxConditionalNesting;
    }

    /**
     * Returns the number of retained include items.
     *
     * @return the non-negative include count
     */
    public int includeCount() {
        return this.includeCount;
    }

    /**
     * Materializes every frame as a root unit of one source map.
     *
     * <p>Units are allocated in depth-first encounter order. Each directive becomes a line followed by one {@code b}
     * body line; include items occupy no text in their parent unit.
     *
     * @param sources the empty or caller-owned source map receiving units
     * @return the built root frame and all recursively built include frames
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @NotNull
    public BuiltFrame build(@NotNull final SourceMap sources) {
        Objects.requireNonNull(sources, "sources");
        return buildFrame(this.root, sources, new BuildCursor());
    }

    /**
     * Returns the immutable parsed root for the independent reference interpreter.
     *
     * @return the root frame
     */
    @NotNull
    Frame root() {
        return this.root;
    }

    /**
     * Freezes one mutable parser frame recursively.
     *
     * @param mutable the parser frame to freeze
     * @return an immutable frame tree
     */
    @NotNull
    private static Frame freeze(@NotNull final MutableFrame mutable) {
        final ArrayList<Item> items = new ArrayList<>(mutable.items.size());
        for (final MutableItem item : mutable.items) {
            if (item instanceof Letter letter) {
                items.add(letter);
            } else {
                final MutableInclude include = (MutableInclude) item;
                items.add(new Include(freeze(include.frame)));
            }
        }
        return new Frame(List.copyOf(items));
    }

    /**
     * Builds one immutable frame and its nested includes.
     *
     * @param frame the parsed frame
     * @param sources the destination source map
     * @param cursor the deterministic unit-name counter
     * @return the materialized frame
     */
    @NotNull
    private static BuiltFrame buildFrame(@NotNull final Frame frame,
            @NotNull final SourceMap sources,
            @NotNull final BuildCursor cursor) {
        final StringBuilder text = new StringBuilder(frame.items.size() * 16);
        final Rendered[] renderings = new Rendered[frame.items.size()];
        for (int index = 0; index < renderings.length; index++) {
            if (frame.items.get(index) instanceof Letter letter) {
                final Rendered rendered = render(letter.symbol);
                renderings[index] = rendered;
                text.append('#').append(rendered.keyword);
                if (!rendered.argument.isEmpty()) {
                    text.append(' ').append(rendered.argument);
                }
                text.append('\n').append("b\n");
            }
        }
        final SourceUnit unit = sources.addRoot(SourceText.of(
                "conditional-" + cursor.nextName(), text.toString()));
        final ArrayList<BuiltItem> built = new ArrayList<>(frame.items.size());
        int offset = 0;
        for (int index = 0; index < renderings.length; index++) {
            final Item item = frame.items.get(index);
            if (item instanceof Letter letter) {
                final Rendered rendered = Objects.requireNonNull(renderings[index], "rendered letter");
                final int lineEnd = offset + 1 + rendered.keyword.length()
                        + (rendered.argument.isEmpty() ? 0 : 1 + rendered.argument.length());
                final int resume = lineEnd + 1;
                built.add(new BuiltDirective(
                        letter.symbol,
                        DirectiveLine.of(
                                unit,
                                unit.span(offset, lineEnd),
                                unit.span(offset + 1, offset + 1 + rendered.keyword.length())),
                        resume));
                offset = resume + 2;
            } else {
                final Include include = (Include) item;
                built.add(new BuiltInclude(buildFrame(include.frame, sources, cursor)));
            }
        }
        return new BuiltFrame(unit, List.copyOf(built));
    }

    /**
     * Maps one script letter to its directive keyword and argument.
     *
     * @param symbol the recognized script letter
     * @return the rendered directive parts
     * @throws IllegalArgumentException if the symbol is not recognized
     */
    @NotNull
    private static Rendered render(final char symbol) {
        return switch (symbol) {
            case 'T' -> new Rendered("if", "T");
            case 'F' -> new Rendered("if", "F");
            case 'I' -> new Rendered("if", "I");
            case 'E' -> new Rendered("if", "");
            case 't' -> new Rendered("elif", "T");
            case 'f' -> new Rendered("elif", "F");
            case 'i' -> new Rendered("elif", "I");
            case 'e' -> new Rendered("elif", "");
            case 'l' -> new Rendered("else", "");
            case 'L' -> new Rendered("else", "x");
            case 'n' -> new Rendered("endif", "");
            case 'N' -> new Rendered("endif", "x");
            case 'D' -> new Rendered("ifdef", "D");
            case 'U' -> new Rendered("ifdef", "U");
            case 'd' -> new Rendered("ifndef", "D");
            case 'u' -> new Rendered("ifndef", "U");
            case 'p' -> new Rendered("elifdef", "D");
            case 'q' -> new Rendered("elifndef", "U");
            default -> throw new IllegalArgumentException("unknown conditional script symbol: " + symbol);
        };
    }

    /**
     * Reports whether one character is a recognized directive symbol.
     *
     * @param symbol the candidate character
     * @return {@code true} for one of the 18 script letters
     */
    private static boolean isDirective(final char symbol) {
        return switch (symbol) {
            case 'T', 'F', 'I', 'E', 't', 'f', 'i', 'e', 'l', 'L', 'n', 'N', 'D', 'U', 'd', 'u', 'p', 'q' -> true;
            default -> false;
        };
    }

    /**
     * Holds constants that do not belong to a parsed instance.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Predefined {

        /**
         * Default nesting limit used without a numeric prefix.
         */
        private static final int DEFAULT_LIMIT = 512;

        /**
         * Prevents construction of the constants holder.
         */
        private Predefined() {
        }
    }

    /**
     * Marks one item retained in a parsed frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Item permits Letter, Include {
    }

    /**
     * Marks one item while parser frames remain mutable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface MutableItem permits Letter, MutableInclude {
    }

    /**
     * Stores one recognized directive letter.
     *
     * @param symbol the compact directive symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Letter(char symbol) implements Item, MutableItem {
    }

    /**
     * Stores one immutable nested include frame.
     *
     * @param frame the included frame
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Include(@NotNull Frame frame) implements Item {
    }

    /**
     * Stores one mutable nested include while parsing.
     *
     * @param frame the mutable child frame
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MutableInclude(@NotNull MutableFrame frame) implements MutableItem {
    }

    /**
     * Stores an immutable sequence of parsed frame items.
     *
     * @param items the ordered directives and includes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull List<Item> items) {
    }

    /**
     * Accumulates one parser frame before it is frozen.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableFrame {

        /**
         * Stores the include depth below the root.
         */
        private final int depth;

        /**
         * Stores parsed items in encounter order.
         */
        @NotNull
        private final ArrayList<MutableItem> items = new ArrayList<>();

        /**
         * Creates an empty parser frame.
         *
         * @param depth the include depth below the root
         */
        private MutableFrame(final int depth) {
            this.depth = depth;
        }
    }

    /**
     * Marks one materialized frame item.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface BuiltItem permits BuiltDirective, BuiltInclude {
    }

    /**
     * Stores one materialized directive and its scanner resume offset.
     *
     * @param symbol the compact directive symbol
     * @param line the recognized source line
     * @param resume the offset after the line terminator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BuiltDirective(char symbol, @NotNull DirectiveLine line, int resume) implements BuiltItem {
    }

    /**
     * Stores one recursively materialized include frame.
     *
     * @param frame the included frame
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BuiltInclude(@NotNull BuiltFrame frame) implements BuiltItem {
    }

    /**
     * Stores one materialized source unit and its ordered items.
     *
     * @param unit the materialized source unit
     * @param items the ordered materialized directives and includes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BuiltFrame(@NotNull SourceUnit unit, @NotNull List<BuiltItem> items) {
    }

    /**
     * Stores the textual spelling of one compact directive symbol.
     *
     * @param keyword the C-family keyword
     * @param argument the optional argument without leading space
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Rendered(@NotNull String keyword, @NotNull String argument) {
    }

    /**
     * Allocates deterministic source names during one build.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BuildCursor {

        /**
         * Stores the next non-negative source-name suffix.
         */
        private int next;

        /**
         * Creates a counter starting at zero.
         */
        private BuildCursor() {
        }

        /**
         * Returns and advances the next suffix.
         *
         * @return the next deterministic source-name suffix
         */
        private int nextName() {
            return this.next++;
        }
    }
}
