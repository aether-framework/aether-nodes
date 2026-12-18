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

package de.splatgames.aether.nodes.format;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures line fitting, indentation, line endings, and text measurement for a {@link DocPrinter}.
 *
 * <h2>Defaults</h2>
 * The shared default uses an 80-column line width, four spaces per indentation level, no tabs, a tab width of four, LF
 * separators, and {@link ColumnWidth#codePoints()}. When tabs are enabled, each {@link Doc.Indent} adds one tab and
 * {@link #indentWidth()} no longer controls that level. An {@link Doc.Align} after the last indent still contributes
 * its requested spaces; an align pending before a later indent becomes one tab, regardless of its space count. The root
 * {@code startIndent} supplied to the printer always consists of spaces.
 *
 * <h2>Units</h2>
 * {@link #tabWidth()} is the layout width charged for indentation tabs. It does not reconfigure the selected column
 * measure. Code that uses {@link ColumnWidth#terminal(int)} normally gives both settings the same tab width.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=printOptions :
 * final PrintOptions options = PrintOptions.defaults()
 *         .withLineWidth(20)
 *         .withTabs(true);
 * final Doc arguments = Docs.join(
 *         Docs.concat(Docs.text(","), Docs.line()),
 *         List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
 * final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
 * return DocPrinter.create(options).print(call);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value semantics and thread safety</h2>
 * Every {@code with} method returns a new immutable instance, even when the requested value is unchanged. Equality and
 * hashing include all six settings. Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocPrinter#create(PrintOptions)
 */
public final class PrintOptions {

    /**
     * Shared immutable defaults.
     */
    @NotNull
    private static final PrintOptions DEFAULTS =
            new PrintOptions(80, 4, false, 4, "\n", ColumnWidth.codePoints());

    /**
     * Maximum configured output column before optional lines break.
     */
    private final int lineWidth;

    /**
     * Number of spaces added by an indent when tabs are disabled.
     */
    private final int indentWidth;

    /**
     * Whether indents are emitted as tabs.
     */
    private final boolean useTabs;

    /**
     * Layout width charged for one emitted indentation tab.
     */
    private final int tabWidth;

    /**
     * Separator emitted for every document line break.
     */
    @NotNull
    private final String lineSeparator;

    /**
     * Strategy used to measure text documents.
     */
    @NotNull
    private final ColumnWidth columnWidth;

    /**
     * Creates one already validated immutable setting set.
     *
     * @param lineWidth the output width in columns
     * @param indentWidth the spaces per indentation level
     * @param useTabs whether indentation levels emit tabs
     * @param tabWidth the layout width of an indentation tab
     * @param lineSeparator the exact output line separator
     * @param columnWidth the text width strategy
     */
    private PrintOptions(final int lineWidth, final int indentWidth, final boolean useTabs, final int tabWidth,
                         @NotNull final String lineSeparator, @NotNull final ColumnWidth columnWidth) {
        this.lineWidth = lineWidth;
        this.indentWidth = indentWidth;
        this.useTabs = useTabs;
        this.tabWidth = tabWidth;
        this.lineSeparator = lineSeparator;
        this.columnWidth = columnWidth;
    }

    /**
     * Returns the shared default setting set.
     *
     * @return width 80, four-space indentation, no tabs, tab width four, LF, and code-point measurement
     */
    @NotNull
    @Contract(pure = true)
    public static PrintOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options with a new maximum line width.
     *
     * @param width the width in {@code [1, 10000]}
     * @return a new immutable setting set
     * @throws IllegalArgumentException if {@code width} is outside {@code [1, 10000]}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withLineWidth(@Range(from = 1, to = 10_000) final int width) {
        requireRange(width, 1, 10_000, "lineWidth");
        return new PrintOptions(width, this.indentWidth, this.useTabs, this.tabWidth, this.lineSeparator,
                this.columnWidth);
    }

    /**
     * Returns options with a new spaces-per-indent value.
     *
     * <p>The value is ignored for {@link Doc.Indent} while tabs are enabled.
     *
     * @param spaces the count in {@code [0, 16]}
     * @return a new immutable setting set
     * @throws IllegalArgumentException if {@code spaces} is outside {@code [0, 16]}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withIndentWidth(@Range(from = 0, to = 16) final int spaces) {
        requireRange(spaces, 0, 16, "indentWidth");
        return new PrintOptions(this.lineWidth, spaces, this.useTabs, this.tabWidth, this.lineSeparator,
                this.columnWidth);
    }

    /**
     * Returns options that enable or disable tab indentation.
     *
     * @param tabs whether each indentation level emits one tab
     * @return a new immutable setting set
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withTabs(final boolean tabs) {
        return new PrintOptions(this.lineWidth, this.indentWidth, tabs, this.tabWidth, this.lineSeparator,
                this.columnWidth);
    }

    /**
     * Returns options with a new layout width for emitted indentation tabs.
     *
     * <p>The selected {@link #columnWidth()} remains unchanged.
     *
     * @param width the tab width in {@code [1, 16]}
     * @return a new immutable setting set
     * @throws IllegalArgumentException if {@code width} is outside {@code [1, 16]}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withTabWidth(@Range(from = 1, to = 16) final int width) {
        requireRange(width, 1, 16, "tabWidth");
        return new PrintOptions(this.lineWidth, this.indentWidth, this.useTabs, width, this.lineSeparator,
                this.columnWidth);
    }

    /**
     * Returns options with a new output line separator.
     *
     * @param separator LF, CRLF, or CR
     * @return a new immutable setting set
     * @throws NullPointerException if {@code separator} is {@code null}
     * @throws IllegalArgumentException if {@code separator} is not LF, CRLF, or CR
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withLineSeparator(@NotNull final String separator) {
        Objects.requireNonNull(separator, "separator");
        if (!separator.equals("\n") && !separator.equals("\r\n") && !separator.equals("\r")) {
            throw new IllegalArgumentException("line separator must be \\n, \\r\\n or \\r");
        }
        return new PrintOptions(this.lineWidth, this.indentWidth, this.useTabs, this.tabWidth, separator,
                this.columnWidth);
    }

    /**
     * Returns options with a new text column measure.
     *
     * @param measure the pure, non-negative width strategy
     * @return a new immutable setting set
     * @throws NullPointerException if {@code measure} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public PrintOptions withColumnWidth(@NotNull final ColumnWidth measure) {
        Objects.requireNonNull(measure, "measure");
        return new PrintOptions(this.lineWidth, this.indentWidth, this.useTabs, this.tabWidth, this.lineSeparator,
                measure);
    }

    /**
     * Returns the maximum output column before an optional line breaks.
     *
     * @return a width in {@code [1, 10000]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 10_000) int lineWidth() {
        return this.lineWidth;
    }

    /**
     * Returns the spaces added by an indent when tabs are disabled.
     *
     * @return a count in {@code [0, 16]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 16) int indentWidth() {
        return this.indentWidth;
    }

    /**
     * Reports whether each indentation level emits a tab.
     *
     * @return {@code true} for tab indentation
     */
    @Contract(pure = true)
    public boolean useTabs() {
        return this.useTabs;
    }

    /**
     * Returns the layout width charged for each indentation tab.
     *
     * @return a width in {@code [1, 16]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 16) int tabWidth() {
        return this.tabWidth;
    }

    /**
     * Returns the exact separator emitted by document line breaks.
     *
     * @return LF, CRLF, or CR
     */
    @NotNull
    @Contract(pure = true)
    public String lineSeparator() {
        return this.lineSeparator;
    }

    /**
     * Returns the strategy used to measure each text document from column zero.
     *
     * @return the configured width strategy
     */
    @NotNull
    @Contract(pure = true)
    public ColumnWidth columnWidth() {
        return this.columnWidth;
    }

    /**
     * Compares all six configured values.
     *
     * @param other the object to compare
     * @return {@code true} when every option is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final PrintOptions options
                && this.lineWidth == options.lineWidth
                && this.indentWidth == options.indentWidth
                && this.useTabs == options.useTabs
                && this.tabWidth == options.tabWidth
                && this.lineSeparator.equals(options.lineSeparator)
                && this.columnWidth.equals(options.columnWidth));
    }

    /**
     * Returns a hash over all six configured values.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.lineWidth, this.indentWidth, this.useTabs, this.tabWidth, this.lineSeparator,
                this.columnWidth);
    }

    /**
     * Returns every setting with the line separator represented by Java escapes.
     *
     * @return a bounded value description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "PrintOptions[lineWidth=" + this.lineWidth
                + ", indentWidth=" + this.indentWidth
                + ", useTabs=" + this.useTabs
                + ", tabWidth=" + this.tabWidth
                + ", lineSeparator=" + escapeSeparator(this.lineSeparator)
                + ", columnWidth=" + this.columnWidth + "]";
    }

    /**
     * Validates a closed integer option range with a stable message.
     *
     * @param value the requested value
     * @param minimum the inclusive lower bound
     * @param maximum the inclusive upper bound
     * @param name the option name
     * @throws IllegalArgumentException if {@code value} is outside the range
     */
    private static void requireRange(final int value, final int minimum, final int maximum,
                                     @NotNull final String name) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be in [" + minimum + ", " + maximum + "]: " + value);
        }
    }

    /**
     * Returns the Java escape spelling of a validated separator.
     *
     * @param separator LF, CRLF, or CR
     * @return {@code "\\n"}, {@code "\\r\\n"}, or {@code "\\r"}
     * @throws IllegalStateException if an internal caller supplies an unvalidated separator
     */
    @NotNull
    private static String escapeSeparator(@NotNull final String separator) {
        return switch (separator) {
            case "\n" -> "\\n";
            case "\r\n" -> "\\r\\n";
            case "\r" -> "\\r";
            default -> throw new IllegalStateException("unsupported line separator");
        };
    }
}
