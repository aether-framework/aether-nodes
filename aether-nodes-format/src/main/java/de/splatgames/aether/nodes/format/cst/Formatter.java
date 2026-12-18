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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Drives post-order concrete-syntax formatting, comment verification and line-based source edits.
 *
 * <h2>Formatting pipeline</h2>
 * A call first applies the configured syntax-error policy, then places comments, walks selected nodes in post-order,
 * prints the returned document and verifies exactly-once comment emission. When a verification parser is configured,
 * the printed text is reparsed to compare token kinds and text and is formatted a second time to check stability.
 * Finally, attached trees receive line-aligned edits from {@link TextDiff}.
 *
 * <p>Malformed source remains a value. {@link SyntaxErrorPolicy#VERBATIM} preserves non-root error regions and reports
 * information {@code AN0903}; {@link SyntaxErrorPolicy#SKIP_FILE} preserves the whole file and reports warning
 * {@code AN0906}. Missing-token diagnostics without an error kind are invisible to these policies, so a caller
 * requiring every parse to be clean checks its parse result first.
 *
 * <h2>Verification problems</h2>
 * Problems are ordered as dropped or duplicated comments, changed tokens ({@code AN0905}), unstable output
 * ({@code AN0904}), then retained error regions. A token change suppresses the idempotence pass because the reparsed
 * tree may belong to another language. Verification callback exceptions propagate unchanged.
 *
 * <h2>Cancellation and bounds</h2>
 * Cancellable overloads check before work and at least every 1,024 proportional walk, comment, verification or diff
 * steps. Tree walks are iterative. Line diff search is bounded by {@link TextDiff#MAX_EDIT_OPERATIONS}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. Concurrent calls are safe when the retained node formatter, comment rule and verification
 * parser are stateless or thread-safe; each call owns a distinct mutable context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NodeFormatter
 * @see FormatOptions
 * @see FormatResult
 */
public final class Formatter {

    /**
     * User callback retained by every formatting call.
     */
    @NotNull
    private final NodeFormatter formatter;

    /**
     * Immutable settings retained by every formatting call.
     */
    @NotNull
    private final FormatOptions options;

    /**
     * Captures one callback and immutable setting set.
     *
     * @param formatter user node callback
     * @param options immutable formatter settings
     */
    private Formatter(@NotNull final NodeFormatter formatter, @NotNull final FormatOptions options) {
        this.formatter = formatter;
        this.options = options;
    }

    /**
     * Creates an immutable formatter.
     *
     * @param formatter post-order node callback
     * @param options immutable formatter settings
     * @return a new formatter retaining both arguments
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Formatter create(@NotNull final NodeFormatter formatter, @NotNull final FormatOptions options) {
        return new Formatter(
                Objects.requireNonNull(formatter, "formatter"), Objects.requireNonNull(options, "options"));
    }

    /**
     * Formats a tree without a cancellable token.
     *
     * @param tree input syntax tree
     * @return a new immutable formatting result
     * @throws NullPointerException if {@code tree} is {@code null}, a callback returns {@code null}, or the configured
     *         verification parser returns {@code null}
     * @throws IllegalArgumentException if comment kinds or a chosen comment owner belong to another registry or tree
     */
    @NotNull
    public FormatResult format(@NotNull final SyntaxTree tree) {
        return this.format(tree, Cancellation.NONE);
    }

    /**
     * Formats a tree while polling cancellation through every proportional stage.
     *
     * <p>A node formatter returning {@code null} fails with a message naming the node. A verification parser returning
     * {@code null} fails with {@code "verification parser returned null"}. Exceptions from the node formatter, comment
     * rule, verifier, printer or cancellation token propagate unchanged.
     *
     * @param tree input syntax tree
     * @param cancellation token checked before and during formatting
     * @return a new immutable formatting result
     * @throws NullPointerException if an argument or callback result described above is {@code null}
     * @throws IllegalArgumentException if comment kinds or a chosen comment owner belong to another registry or tree
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public FormatResult format(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(cancellation, "cancellation");
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final String input = tree.text();
        final SyntaxNode root = tree.root();
        if (this.options.errorPolicy() == SyntaxErrorPolicy.SKIP_FILE && root.containsError()) {
            final List<TextEdit> edits = tree.unit() == null ? null : List.of();
            final SyntaxProblem skipped = new SyntaxProblem(
                    FormatCodes.SKIPPED_ERRORS,
                    TextRange.of(0, input.length()),
                    FormatCodes.SKIPPED_ERRORS.template().bind().toPlainString());
            return new FormatResult(input, false, edits, List.of(skipped), true);
        }

        final CommentMap comments = CommentMap.build(
                root, this.options.commentKinds(), this.options.commentRule(), cancellation);
        final FormatRun run = new FormatRun(tree, input, this.formatter, this.options, comments, cadence);
        final Doc document = run.run();
        final String text = DocPrinter.create(this.options.print()).print(document, cancellation);
        final ArrayList<SyntaxProblem> problems = new ArrayList<>(comments.verifyEmitted(document, cancellation));

        final Function<? super String, ? extends SyntaxTree> verifier = this.options.verifier();
        if (verifier != null) {
            final SyntaxTree reparsed = Objects.requireNonNull(
                    verifier.apply(text), "verification parser returned null");
            final SyntaxProblem tokensChanged = OutputChecks.tokensChanged(
                    tree, reparsed, input.length(), cancellation);
            if (tokensChanged != null) {
                problems.add(tokensChanged);
            } else {
                final String again = this.formatTextWithoutVerification(reparsed, cancellation);
                if (!again.equals(text)) {
                    problems.add(OutputChecks.notIdempotent(text, again, input.length(), cancellation));
                }
            }
        }

        if (run.regionCount() > 0) {
            final TextRange range = Objects.requireNonNull(run.firstRegionRange(), "firstRegionRange");
            problems.add(new SyntaxProblem(
                    FormatCodes.VERBATIM_ERRORS,
                    range,
                    FormatCodes.VERBATIM_ERRORS.template()
                            .bind(Arg.count("regions", run.regionCount(), "region", "regions"))
                            .toPlainString()));
        }
        final SourceId unit = tree.unit();
        final List<TextEdit> edits = unit == null
                ? null : TextDiff.minimalEdits(unit, input, text, cancellation);
        return new FormatResult(text, !text.equals(input), edits, problems, false);
    }

    /**
     * Builds the complete formatter document without printing, verification, problems or edits.
     *
     * <p>Under {@link SyntaxErrorPolicy#SKIP_FILE}, an erroneous root produces one literal document containing complete
     * input text. The method is intended for formatter tests and document-structure debugging.
     *
     * @param tree input syntax tree
     * @param cancellation token checked before and during document construction
     * @return the complete root document
     * @throws NullPointerException if an argument or the node formatter's result is {@code null}
     * @throws IllegalArgumentException if comment kinds or a chosen comment owner belong to another registry or tree
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public Doc toDoc(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(cancellation, "cancellation");
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final String input = tree.text();
        final SyntaxNode root = tree.root();
        if (this.options.errorPolicy() == SyntaxErrorPolicy.SKIP_FILE && root.containsError()) {
            return Docs.literalText(input);
        }
        final CommentMap comments = CommentMap.build(
                root, this.options.commentKinds(), this.options.commentRule(), cancellation);
        return new FormatRun(tree, input, this.formatter, this.options, comments, cadence).run();
    }

    /**
     * Formats one verification tree through policy, placement, post-order callbacks and printing only.
     *
     * @param tree reparsed formatter output
     * @param cancellation token checked by every proportional stage
     * @return complete second-pass text
     */
    @NotNull
    private String formatTextWithoutVerification(@NotNull final SyntaxTree tree,
                                                 @NotNull final Cancellation cancellation) {
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final String input = tree.text();
        final SyntaxNode root = tree.root();
        if (this.options.errorPolicy() == SyntaxErrorPolicy.SKIP_FILE && root.containsError()) {
            return input;
        }
        final CommentMap comments = CommentMap.build(
                root, this.options.commentKinds(), this.options.commentRule(), cancellation);
        final Doc document = new FormatRun(
                tree, input, this.formatter, this.options, comments, cadence).run();
        return DocPrinter.create(this.options.print()).print(document, cancellation);
    }

    /**
     * Returns a bounded summary without callback implementation names.
     *
     * @return the retained options summary
     */
    @NotNull
    @Override
    public String toString() {
        return "Formatter[options=" + this.options + "]";
    }
}
