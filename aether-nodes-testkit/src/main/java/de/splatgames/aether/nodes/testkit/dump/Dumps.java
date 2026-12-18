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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Produces deterministic snapshot strings for syntax trees, parse results, token buffers and diagnostics.
 *
 * <h2>Formats</h2>
 * Tree and S-expression output delegates to {@link SyntaxDump}; token output delegates to
 * {@link TokenBuffer#dump()}; and full diagnostic output delegates to {@link RawRenderer}. The parse format combines
 * an indented tree with one compact escaped line per diagnostic in list order. Core kind names remain unqualified, so
 * kinds from different registry namespaces that share a simple name are indistinguishable in tree output.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseSnapshot :
 * final LanguageResult<SyntaxTree> result = TINY.parse("a + ?");
 * expect("""
 *         ROOT@0..5
 *           IDENT@0..1 "a"
 *           WHITESPACE@1..2 " "
 *           PLUS@2..3 "+"
 *           WHITESPACE@3..4 " "
 *           ERROR@4..5
 *             UNKNOWN@4..5 "?"
 *           EOF@5..5 ""
 *         error[AN0100]@4..5: unexpected character `?`
 *         error[AN0201]@4..5: stray token
 *         """).assertMatches(Dumps.parse(result));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation</h2>
 * Every cancellation overload checks its policy before reading the input, including empty lists and one-node trees.
 * Cancellation throws {@link de.splatgames.aether.nodes.control.CancelledException}; no partial string is returned.
 * Tree and token traversal retain the owning core API's bounded checks. Range removal checks every 1,024 lines and
 * diagnostic loops check every 256 entries.
 *
 * <h2>Determinism and cost</h2>
 * Diagnostics retain insertion order. Output uses no locale, timestamp, identity hash or unordered iteration. Tree
 * rendering is iterative and linear in output length; indentation makes that length quadratic for a single deep chain.
 * Disabling ranges adds one linear pass over the rendered tree. No argument is mutated.
 *
 * <h2>Thread safety</h2>
 * All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeDumpOptions
 * @see DumpText
 */
public final class Dumps {

    /**
     * Number of tree lines processed between cancellation checks while removing ranges.
     */
    private static final int RANGE_CANCELLATION_INTERVAL = 1_024;

    /**
     * Number of diagnostics processed between cancellation checks.
     */
    private static final int DIAGNOSTIC_CANCELLATION_INTERVAL = 256;

    /**
     * Prevents construction of the dump-operation container.
     */
    private Dumps() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a tree with ranges and sibling trivia.
     *
     * @param tree the syntax tree, including a detached tree
     * @return a new non-empty dump ending in exactly one newline
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String tree(@NotNull final SyntaxTree tree) {
        return tree(tree, TreeDumpOptions.defaults(), Cancellation.NONE);
    }

    /**
     * Renders a tree with selected range and trivia presentation.
     *
     * @param tree the syntax tree, including a detached tree
     * @param options the range and trivia settings
     * @return a new non-empty dump ending in exactly one newline
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String tree(@NotNull final SyntaxTree tree, @NotNull final TreeDumpOptions options) {
        return tree(tree, options, Cancellation.NONE);
    }

    /**
     * Renders a tree with selected presentation and bounded cancellation checks.
     *
     * <p>Ranges are half-open UTF-16 offsets. When ranges are disabled, token text and attached-trivia prefixes remain
     * unchanged. The result always ends in exactly one newline.
     *
     * @param tree the syntax tree, including a detached tree
     * @param options the range and trivia settings
     * @param cancellation the cancellation policy checked before traversal and during proportional work
     * @return a new complete non-empty dump
     * @throws NullPointerException if any argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static String tree(@NotNull final SyntaxTree tree, @NotNull final TreeDumpOptions options,
                              @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final String dump = SyntaxDump.indented(tree.root(), options.trivia(), cancellation);
        return options.ranges() ? dump : stripRanges(dump, cancellation);
    }

    /**
     * Renders a language result with default tree options and compact diagnostic lines.
     *
     * <p>A result without a tree starts with exactly {@code <no tree>\n}. Diagnostic lines retain list order. Each line
     * contains lower-case severity, optional code, optional raw anchor offsets and an escaped plain message. Source
     * unit identity is deliberately absent; use {@link #diagnostics(SourceMap, DiagnosticList)} for multi-unit
     * locations.
     *
     * @param result the finished language result
     * @return a new parse dump ending in exactly one newline
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String parse(@NotNull final LanguageResult<SyntaxTree> result) {
        return parse(result, Cancellation.NONE);
    }

    /**
     * Renders a language result with default tree options and bounded cancellation checks.
     *
     * <p>A missing value is represented by {@code <no tree>\n}, including when the diagnostic list is empty. Source
     * units are omitted from compact diagnostic offsets; use {@link #diagnostics(SourceMap, DiagnosticList,
     * Cancellation)} when the distinction matters.
     *
     * @param result the finished language result
     * @param cancellation the cancellation policy checked before reading the result and during proportional work
     * @return a new complete parse dump ending in exactly one newline
     * @throws NullPointerException if either argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String parse(@NotNull final LanguageResult<SyntaxTree> result,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final SyntaxTree tree = result.value();
        final StringBuilder dump = new StringBuilder();
        if (tree == null) {
            dump.append("<no tree>\n");
        } else {
            dump.append(tree(tree, TreeDumpOptions.defaults(), cancellation));
        }
        cancellation.checkCancelled();
        appendDiagnostics(dump, result.diagnostics(), cancellation);
        return dump.toString();
    }

    /**
     * Renders an explicit tree and diagnostic list with default tree options.
     *
     * <p>With an empty diagnostic list, the result is byte-identical to {@link #tree(SyntaxTree)}.
     *
     * @param tree the syntax tree, including a detached tree
     * @param diagnostics diagnostics appended in list order
     * @return a new parse dump ending in exactly one newline
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String parse(@NotNull final SyntaxTree tree, @NotNull final DiagnosticList diagnostics) {
        return parse(tree, diagnostics, Cancellation.NONE);
    }

    /**
     * Renders an explicit tree and diagnostic list with bounded cancellation checks.
     *
     * <p>Compact diagnostic locations are raw half-open offsets with no source-unit identity. Messages use
     * {@link DumpText#escape(CharSequence)}, so every diagnostic occupies one line.
     *
     * @param tree the syntax tree, including a detached tree
     * @param diagnostics diagnostics appended in list order
     * @param cancellation the cancellation policy checked before traversal and during proportional work
     * @return a new complete parse dump ending in exactly one newline
     * @throws NullPointerException if any argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static String parse(@NotNull final SyntaxTree tree, @NotNull final DiagnosticList diagnostics,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final StringBuilder dump = new StringBuilder(tree(tree, TreeDumpOptions.defaults(), cancellation));
        cancellation.checkCancelled();
        appendDiagnostics(dump, diagnostics, cancellation);
        return dump.toString();
    }

    /**
     * Renders a tree as an S-expression without a trailing newline.
     *
     * <p>Trivia and EOF are omitted. Snapshot normalization may append a newline when comparing this value, but the
     * returned string itself does not contain one.
     *
     * @param tree the syntax tree, including a detached tree
     * @return a new deterministic S-expression without a trailing newline
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String sexpr(@NotNull final SyntaxTree tree) {
        return sexpr(tree, Cancellation.NONE);
    }

    /**
     * Renders a tree as an S-expression with bounded cancellation checks.
     *
     * @param tree the syntax tree, including a detached tree
     * @param cancellation the cancellation policy checked before traversal and by the core renderer
     * @return a new complete S-expression without a trailing newline
     * @throws NullPointerException if either argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String sexpr(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        return SyntaxDump.sexpr(tree.root(), cancellation);
    }

    /**
     * Renders a token buffer in its core-owned line format.
     *
     * @param tokens the complete token buffer carrying its source text
     * @return a new dump with one newline-terminated line per token and its attached diagnostics
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @see TokenBuffer#dump()
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String tokens(@NotNull final TokenBuffer tokens) {
        return tokens(tokens, Cancellation.NONE);
    }

    /**
     * Renders a token buffer in its core-owned line format with bounded cancellation checks.
     *
     * @param tokens the complete token buffer carrying its source text
     * @param cancellation the cancellation policy checked before and during token traversal
     * @return a new complete token dump
     * @throws NullPointerException if either argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @see TokenBuffer#dump(Cancellation)
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String tokens(@NotNull final TokenBuffer tokens, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        return tokens.dump(cancellation);
    }

    /**
     * Renders diagnostics in the complete raw semantic format.
     *
     * <p>Diagnostics retain list order. An empty list produces the empty string.
     *
     * @param sources the source lineage owning every diagnostic span
     * @param diagnostics diagnostics rendered in list order
     * @return a new raw rendering, or the empty string for an empty list
     * @throws NullPointerException if either argument is {@code null}
     * @throws UncheckedIOException if the renderer unexpectedly rejects the string destination
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String diagnostics(@NotNull final SourceMap sources,
                                     @NotNull final DiagnosticList diagnostics) {
        return diagnostics(sources, diagnostics, Cancellation.NONE);
    }

    /**
     * Renders diagnostics in the complete raw semantic format with bounded cancellation checks.
     *
     * <p>The cancellation policy is checked even for an empty list. No partial string is returned.
     *
     * @param sources the source lineage owning every diagnostic span
     * @param diagnostics diagnostics rendered in list order
     * @param cancellation the cancellation policy checked before work and every 256 entries
     * @return a new complete raw rendering, or the empty string for an empty list
     * @throws NullPointerException if any argument is {@code null}
     * @throws UncheckedIOException if the renderer unexpectedly rejects the string destination
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static String diagnostics(@NotNull final SourceMap sources, @NotNull final DiagnosticList diagnostics,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final StringBuilder dump = new StringBuilder();
        final RawRenderer renderer = RawRenderer.standard();
        int index = 0;
        try {
            for (final Diagnostic diagnostic : diagnostics) {
                if (index % DIAGNOSTIC_CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                renderer.render(diagnostic, sources, dump);
                index++;
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("diagnostic renderer failed while writing a string", exception);
        }
        return new String(dump);
    }

    /**
     * Appends compact one-line diagnostics in their retained order.
     *
     * @param out the parse-dump destination after its tree block
     * @param diagnostics diagnostics in presentation order
     * @param cancellation the policy checked every 256 entries
     */
    @Contract(mutates = "param1")
    private static void appendDiagnostics(@NotNull final StringBuilder out,
                                          @NotNull final DiagnosticList diagnostics,
                                          @NotNull final Cancellation cancellation) {
        int index = 0;
        for (final Diagnostic diagnostic : diagnostics) {
            if (index % DIAGNOSTIC_CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            appendDiagnostic(out, diagnostic);
            index++;
        }
    }

    /**
     * Appends one compact diagnostic and its terminating newline.
     *
     * @param out the parse-dump destination
     * @param diagnostic the immutable diagnostic
     */
    @Contract(mutates = "param1")
    private static void appendDiagnostic(@NotNull final StringBuilder out,
                                         @NotNull final Diagnostic diagnostic) {
        out.append(severityName(diagnostic.severity()));
        final DiagnosticCode code = diagnostic.code();
        if (code != null) {
            out.append('[').append(code.id()).append(']');
        }
        final Span span = diagnostic.anchorSpan();
        if (span != null) {
            out.append('@').append(span.start()).append("..").append(span.end());
        }
        out.append(": ");
        DumpText.appendEscaped(out, diagnostic.message().toPlainString());
        out.append('\n');
    }

    /**
     * Maps every severity to the parse format's single-token spelling.
     *
     * @param severity the exact diagnostic severity
     * @return the lower-case stable spelling
     */
    @NotNull
    @Contract(pure = true)
    private static String severityName(@NotNull final Severity severity) {
        return switch (severity) {
            case HINT -> "hint";
            case INFO -> "info";
            case WARNING -> "warning";
            case ERROR -> "error";
            case BUG -> "bug";
        };
    }

    /**
     * Removes the first valid range field from each newline-terminated syntax line.
     *
     * <p>Malformed lines are preserved defensively. Core syntax kinds cannot contain {@code @}, so the first occurrence
     * uniquely identifies the range separator while token text after the range remains untouched.
     *
     * @param dump the core indented dump ending in a newline
     * @param cancellation the policy checked every 1,024 processed lines
     * @return a new range-free dump
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    private static String stripRanges(@NotNull final String dump, @NotNull final Cancellation cancellation) {
        final StringBuilder stripped = new StringBuilder(dump.length());
        int lineStart = 0;
        int lines = 0;
        while (lineStart < dump.length()) {
            final int newline = dump.indexOf('\n', lineStart);
            final int lineEnd = newline < 0 ? dump.length() : newline;
            final int at = dump.indexOf('@', lineStart);
            if (at < 0 || at >= lineEnd) {
                stripped.append(dump, lineStart, lineEnd);
            } else {
                int cursor = at + 1;
                final int startDigits = cursor;
                while (cursor < lineEnd && isAsciiDigit(dump.charAt(cursor))) {
                    cursor++;
                }
                final boolean separator = cursor > startDigits
                        && cursor + 1 < lineEnd
                        && dump.charAt(cursor) == '.'
                        && dump.charAt(cursor + 1) == '.';
                if (separator) {
                    cursor += 2;
                }
                final int endDigits = cursor;
                while (separator && cursor < lineEnd && isAsciiDigit(dump.charAt(cursor))) {
                    cursor++;
                }
                if (separator && cursor > endDigits) {
                    stripped.append(dump, lineStart, at).append(dump, cursor, lineEnd);
                } else {
                    stripped.append(dump, lineStart, lineEnd);
                }
            }
            if (newline >= 0) {
                stripped.append('\n');
                lineStart = newline + 1;
            } else {
                lineStart = dump.length();
            }
            lines++;
            if (lines % RANGE_CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
        }
        return stripped.toString();
    }

    /**
     * Tests one code unit against the range grammar's ASCII digit class.
     *
     * @param unit the candidate code unit
     * @return {@code true} only for {@code 0} through {@code 9}
     */
    @Contract(pure = true)
    private static boolean isAsciiDigit(final char unit) {
        return unit >= '0' && unit <= '9';
    }
}
