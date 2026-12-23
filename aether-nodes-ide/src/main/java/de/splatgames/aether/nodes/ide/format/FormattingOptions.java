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

package de.splatgames.aether.nodes.ide.format;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Describes client preferences supplied to a formatting provider.
 *
 * <p>The three whitespace and newline flags are requests to the formatter. The analysis host never rewrites the
 * provider's text itself, because doing so without language knowledge could alter literal contents. A provider decides
 * how each option applies to malformed or partially formatted source.
 *
 * <h2>Range formatting</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=rangeFormatting :
 * final FormattingProvider provider = (context, options) ->
 *         context.text().asString().replaceAll(" +", " ");
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .formatting(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///range-format.words", "a  b\nx\nc  d\n");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///range-format.words"));
 *     return analysis.format(file, TextRange.of(8, 9),
 *                     FormattingOptions.defaults(), Cancellation.NONE).stream()
 *             .map(edit -> edit.range().start() + ".." + edit.range().end()
 *                     + " -> " + edit.newText().replace("\n", "\\n"))
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe. Every {@code with*} method returns a distinct copy, including when the
 * requested value equals the current value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormattingProvider
 */
public final class FormattingOptions {

    /**
     * Largest accepted indentation width in UTF-16 space characters.
     */
    public static final int MAX_TAB_SIZE = 64;

    /**
     * Shared conventional four-space formatting options.
     */
    @NotNull
    private static final FormattingOptions DEFAULTS = new FormattingOptions(4, true, false, false, false);

    /**
     * Width requested for one indentation level.
     */
    private final int tabSize;

    /**
     * Whether indentation uses spaces instead of tab characters.
     */
    private final boolean insertSpaces;

    /**
     * Whether the formatter should remove line-ending whitespace.
     */
    private final boolean trimTrailingWhitespace;

    /**
     * Whether the formatter should ensure one final line terminator.
     */
    private final boolean insertFinalNewline;

    /**
     * Whether the formatter should remove surplus final line terminators.
     */
    private final boolean trimFinalNewlines;

    /**
     * Creates one validated immutable option set.
     *
     * @param tabSize indentation width in {@code 1..64}
     * @param insertSpaces whether indentation uses spaces
     * @param trimTrailingWhitespace whether trailing whitespace is requested to be removed
     * @param insertFinalNewline whether a final newline is requested
     * @param trimFinalNewlines whether surplus final newlines are requested to be removed
     * @throws IllegalArgumentException if {@code tabSize} is outside {@code 1..64}
     */
    private FormattingOptions(final int tabSize, final boolean insertSpaces,
                              final boolean trimTrailingWhitespace, final boolean insertFinalNewline,
                              final boolean trimFinalNewlines) {
        checkTabSize(tabSize);
        this.tabSize = tabSize;
        this.insertSpaces = insertSpaces;
        this.trimTrailingWhitespace = trimTrailingWhitespace;
        this.insertFinalNewline = insertFinalNewline;
        this.trimFinalNewlines = trimFinalNewlines;
    }

    /**
     * Returns conventional four-space indentation with all trimming requests disabled.
     *
     * @return the shared immutable default options
     */
    @NotNull
    @Contract(pure = true)
    public static FormattingOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Creates options with indentation preferences and all trimming requests disabled.
     *
     * @param tabSize indentation width in {@code 1..64}
     * @param insertSpaces whether indentation uses spaces instead of tabs
     * @return a new formatting option set
     * @throws IllegalArgumentException if {@code tabSize} is outside {@code 1..64}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static FormattingOptions of(@Range(from = 1, to = MAX_TAB_SIZE) final int tabSize,
                                       final boolean insertSpaces) {
        return new FormattingOptions(tabSize, insertSpaces, false, false, false);
    }

    /**
     * Copies these options with another indentation width.
     *
     * @param value indentation width in {@code 1..64}
     * @return a new option set with the requested width
     * @throws IllegalArgumentException if {@code value} is outside {@code 1..64}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public FormattingOptions withTabSize(@Range(from = 1, to = MAX_TAB_SIZE) final int value) {
        return new FormattingOptions(value, this.insertSpaces, this.trimTrailingWhitespace,
                this.insertFinalNewline, this.trimFinalNewlines);
    }

    /**
     * Copies these options with another indentation character policy.
     *
     * @param value whether indentation uses spaces instead of tabs
     * @return a new option set with the requested policy
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public FormattingOptions withInsertSpaces(final boolean value) {
        return new FormattingOptions(this.tabSize, value, this.trimTrailingWhitespace,
                this.insertFinalNewline, this.trimFinalNewlines);
    }

    /**
     * Copies these options with another trailing-whitespace request.
     *
     * @param value whether the formatter should remove line-ending whitespace
     * @return a new option set with the requested policy
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public FormattingOptions withTrimTrailingWhitespace(final boolean value) {
        return new FormattingOptions(this.tabSize, this.insertSpaces, value,
                this.insertFinalNewline, this.trimFinalNewlines);
    }

    /**
     * Copies these options with another final-newline request.
     *
     * @param value whether the formatter should ensure a final newline
     * @return a new option set with the requested policy
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public FormattingOptions withInsertFinalNewline(final boolean value) {
        return new FormattingOptions(this.tabSize, this.insertSpaces, this.trimTrailingWhitespace,
                value, this.trimFinalNewlines);
    }

    /**
     * Copies these options with another final-newline trimming request.
     *
     * @param value whether the formatter should remove surplus final newlines
     * @return a new option set with the requested policy
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public FormattingOptions withTrimFinalNewlines(final boolean value) {
        return new FormattingOptions(this.tabSize, this.insertSpaces, this.trimTrailingWhitespace,
                this.insertFinalNewline, value);
    }

    /**
     * Returns the requested indentation width.
     *
     * @return a width in {@code 1..64}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_TAB_SIZE) int tabSize() {
        return this.tabSize;
    }

    /**
     * Reports whether indentation uses spaces rather than tab characters.
     *
     * @return {@code true} for spaces or {@code false} for tabs
     */
    @Contract(pure = true)
    public boolean insertSpaces() {
        return this.insertSpaces;
    }

    /**
     * Reports the trailing-whitespace removal request.
     *
     * @return whether the formatter should remove line-ending whitespace
     */
    @Contract(pure = true)
    public boolean trimTrailingWhitespace() {
        return this.trimTrailingWhitespace;
    }

    /**
     * Reports the final-newline insertion request.
     *
     * @return whether the formatter should ensure a final newline
     */
    @Contract(pure = true)
    public boolean insertFinalNewline() {
        return this.insertFinalNewline;
    }

    /**
     * Reports the surplus-final-newline removal request.
     *
     * @return whether the formatter should remove surplus final newlines
     */
    @Contract(pure = true)
    public boolean trimFinalNewlines() {
        return this.trimFinalNewlines;
    }

    /**
     * Materializes one indentation level from these options.
     *
     * @return one tab when tabs are requested, otherwise {@link #tabSize()} spaces
     */
    @NotNull
    @Contract(pure = true)
    public String indentUnit() {
        return this.insertSpaces ? " ".repeat(this.tabSize) : "\t";
    }

    /**
     * Compares all formatting preferences.
     *
     * @param object the value to compare
     * @return whether every option has the same value
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return object instanceof FormattingOptions other
                && this.tabSize == other.tabSize
                && this.insertSpaces == other.insertSpaces
                && this.trimTrailingWhitespace == other.trimTrailingWhitespace
                && this.insertFinalNewline == other.insertFinalNewline
                && this.trimFinalNewlines == other.trimFinalNewlines;
    }

    /**
     * Hashes every preference deterministically.
     *
     * @return the deterministic option hash
     */
    @Override
    public int hashCode() {
        int hash = this.tabSize;
        hash = 31 * hash + (this.insertSpaces ? 1 : 0);
        hash = 31 * hash + (this.trimTrailingWhitespace ? 1 : 0);
        hash = 31 * hash + (this.insertFinalNewline ? 1 : 0);
        hash = 31 * hash + (this.trimFinalNewlines ? 1 : 0);
        return hash;
    }

    /**
     * Returns every bounded formatting preference.
     *
     * @return a complete deterministic option summary
     */
    @NotNull
    @Override
    public String toString() {
        return "FormattingOptions[tabSize=" + this.tabSize
                + ", insertSpaces=" + this.insertSpaces
                + ", trimTrailingWhitespace=" + this.trimTrailingWhitespace
                + ", insertFinalNewline=" + this.insertFinalNewline
                + ", trimFinalNewlines=" + this.trimFinalNewlines + "]";
    }

    /**
     * Validates one indentation width.
     *
     * @param value the width to validate
     * @throws IllegalArgumentException if {@code value} is outside {@code 1..64}
     */
    private static void checkTabSize(final int value) {
        if (value < 1 || value > MAX_TAB_SIZE) {
            throw new IllegalArgumentException("tab size " + value + " is outside 1.." + MAX_TAB_SIZE);
        }
    }
}
