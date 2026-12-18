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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.internal.BreakPropagation;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.PrintOutput;
import de.splatgames.aether.nodes.format.internal.PrintRun;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Prints immutable {@link Doc} values with deterministic width-aware layout.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=printCall :
 * final Doc arguments = Docs.join(
 *         Docs.concat(Docs.text(","), Docs.line()),
 *         List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
 * final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
 * final String narrow = DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(call);
 * final String wide = DocPrinter.defaults().print(call);
 * return narrow + "|" + wide;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Layout algorithm</h2>
 * Before output, an iterative walk propagates hard lines, literal lines, break-parent markers, and explicitly breaking
 * nested groups to every enclosing group. The print loop then chooses each unforced group by measuring its flat
 * contents through the remainder of enclosing content up to the next possible line break. Exact fits stay flat. An
 * over-wide text
 * is still written whole, while the surrounding group breaks at its next line opportunity.
 *
 * <p>An if-break follows its current mode or the last mode recorded for its exact group-id instance. A group id not yet
 * printed selects the flat branch. Fills independently choose whether each next content and separator pair stays flat.
 * Line suffixes remain queued until a break, a suffix boundary, or the end of the document, and retain registration
 * order. Hard lines found while a fill is temporarily flat cause the next group to be measured again.
 *
 * <p>Only printer-generated indentation and flat spaces are discarded before a following line break. User text is
 * never trimmed, and trailing generated whitespace is retained when it ends the whole document. A literal line resumes
 * at column zero; every other broken line emits the caller's root spaces followed by document-owned indentation.
 *
 * <h2>Embedding and positions</h2>
 * {@code startIndent} is both the display column where the caller currently stands and the number of root spaces
 * emitted after a non-literal break. Root spaces remain spaces when tab indentation is enabled. In tab mode, alignment
 * after the last document indent remains spaces, but alignment pending before a document indent becomes one tab.
 * Listener offsets, lines, and columns are relative to the output of one call. Line-zero listener columns therefore
 * exclude {@code startIndent}. Layout widths use {@link ColumnWidth}; listener offsets and columns always use UTF-16
 * units.
 *
 * <h2>Limits and cancellation</h2>
 * Cancellation is checked before any traversal and after every 1,024 propagation, fitting, or printing steps. One
 * fitting probe inspects at most 100,000 commands; reaching the bound makes that group break. Output is limited to
 * {@link Integer#MAX_VALUE} UTF-16 units so every listener position remains representable. Traversals are iterative and
 * impose no document-depth limit.
 *
 * <h2>Performance</h2>
 * Printing executes a number of commands linear in the unfolded document. A group measurement is bounded by both the
 * remaining line width and 100,000 zero-width commands. An uninterrupted subtree of text and structural wrappers is
 * measured once and memoized when it is over-wide, so deeply nested groups around over-wide text remain linear. A
 * fitting subtree still undergoes the bounded probe for every enclosing group. Consequently, a document with many
 * zero-width structural wrappers can require up to 100,000 probe steps per group, or {@code O(n * 100000)} work in the
 * worst case. Indentation derivation is constant time and is rendered only when kept.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every print call owns independent mutable state, so one printer may be used
 * concurrently. The supplied appendable, listener, cancellation token, annotations, and custom column measure retain
 * their own thread-safety requirements.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Docs
 * @see PrintOptions
 */
public final class DocPrinter {

    /**
     * Shared printer using the shared default options.
     */
    @NotNull
    private static final DocPrinter DEFAULTS = new DocPrinter(PrintOptions.defaults());

    /**
     * Immutable settings used by every call.
     */
    @NotNull
    private final PrintOptions options;

    /**
     * Creates a printer around one validated immutable setting set.
     *
     * @param options the settings retained by the printer
     */
    private DocPrinter(@NotNull final PrintOptions options) {
        this.options = options;
    }

    /**
     * Returns the shared printer with {@link PrintOptions#defaults()}.
     *
     * @return the shared default printer
     */
    @NotNull
    @Contract(pure = true)
    public static DocPrinter defaults() {
        return DEFAULTS;
    }

    /**
     * Creates a printer retaining the supplied immutable options.
     *
     * @param options the setting set to retain
     * @return a new printer
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DocPrinter create(@NotNull final PrintOptions options) {
        return new DocPrinter(Objects.requireNonNull(options, "options"));
    }

    /**
     * Returns the immutable options retained by the printer.
     *
     * @return the exact option instance supplied at creation
     */
    @NotNull
    @Contract(pure = true)
    public PrintOptions options() {
        return this.options;
    }

    /**
     * Prints a document to a new string without cancellation.
     *
     * @param doc the document to print
     * @return the complete formatted output
     * @throws NullPointerException if {@code doc} is {@code null}
     * @throws IllegalArgumentException if the output exceeds {@link Integer#MAX_VALUE} UTF-16 units
     * @throws IllegalStateException if the configured column measure returns a negative width
     */
    @NotNull
    public String print(@NotNull final Doc doc) {
        return this.print(doc, Cancellation.NONE);
    }

    /**
     * Prints a document to a new string with cooperative cancellation.
     *
     * @param doc the document to print
     * @param cancellation the token checked before work and at the documented cadence
     * @return the complete formatted output
     * @throws NullPointerException if {@code doc} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalArgumentException if the output exceeds {@link Integer#MAX_VALUE} UTF-16 units
     * @throws IllegalStateException if the configured column measure returns a negative width
     */
    @NotNull
    public String print(@NotNull final Doc doc, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(cancellation, "cancellation");
        final StringBuilder result = new StringBuilder();
        this.print(doc, result, 0, DocPrintListener.none(), cancellation);
        return result.toString();
    }

    /**
     * Prints a document into an appendable with root indentation, listener events, and cancellation.
     *
     * <p>Every argument and the root-indent bound are checked before anything is written. If any later failure occurs,
     * the appendable contains an unspecified prefix of the successful output; pending whitespace may be absent. An I/O
     * failure is wrapped immediately, while listener and column-measure runtime exceptions propagate unchanged.
     *
     * @param doc the document to print
     * @param out the destination appendable
     * @param startIndent the starting display column and root-space count in {@code [0, 10000]}
     * @param listener the synchronous annotation listener
     * @param cancellation the cooperative cancellation token
     * @throws NullPointerException if any reference argument is {@code null}
     * @throws IllegalArgumentException if {@code startIndent} is outside {@code [0, 10000]} or output exceeds
     *         {@link Integer#MAX_VALUE} UTF-16 units
     * @throws IllegalStateException if the configured column measure returns a negative width
     * @throws UncheckedIOException if the destination rejects an append
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    public void print(@NotNull final Doc doc, @NotNull final Appendable out,
                      @Range(from = 0, to = 10_000) final int startIndent,
                      @NotNull final DocPrintListener listener, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(cancellation, "cancellation");
        if (startIndent < 0 || startIndent > 10_000) {
            throw new IllegalArgumentException("startIndent must be in [0, 10000]: " + startIndent);
        }

        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final BreakPropagation propagation = BreakPropagation.compute(doc, cadence);
        final PrintOutput output = new PrintOutput(out, this.options.lineSeparator(), listener);
        new PrintRun(this.options, output, cadence, propagation).run(doc, startIndent);
    }

    /**
     * Returns the retained options without defining value equality for printers.
     *
     * @return a bounded printer description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "DocPrinter[" + this.options + "]";
    }
}
