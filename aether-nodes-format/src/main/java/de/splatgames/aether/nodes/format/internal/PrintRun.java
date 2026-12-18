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

import de.splatgames.aether.nodes.format.ColumnWidth;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.GroupId;
import de.splatgames.aether.nodes.format.PrintOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Executes one iterative document print and its bounded fitting probes.
 *
 * <p>The main stack, pending suffix queue, and identity-keyed group-mode table belong to one call. Fitting never
 * mutates the main stack or mode table and stops after a fixed command budget. Flat widths of uninterrupted structural
 * subtrees are memoized only to prove an over-wide group cannot fit, preventing repeated scans around over-wide text.
 * A known fitting width leaves the normal bounded probe intact, so its zero-width wrappers still count toward that
 * probe's budget.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PrintRun {

    /**
     * Maximum number of commands inspected by one fitting probe.
     */
    public static final int FITS_COMMAND_LIMIT = 100_000;

    /**
     * Shared hard line used when a suffix boundary must force pending suffixes out.
     */
    @NotNull
    private static final Doc.Line HARD_LINE = new Doc.Line(Doc.LineKind.HARD);

    /**
     * Sentinel for a document whose flat width cannot be determined without executing layout semantics.
     */
    private static final long UNKNOWN_FLAT_WIDTH = -1L;

    /**
     * Immutable settings for this call.
     */
    @NotNull
    private final PrintOptions options;

    /**
     * Deferred-whitespace output state.
     */
    @NotNull
    private final PrintOutput output;

    /**
     * Shared cancellation cadence for propagation, fitting, and printing.
     */
    @NotNull
    private final CancellationCadence cadence;

    /**
     * Forced-mode result for all reachable groups.
     */
    @NotNull
    private final BreakPropagation propagation;

    /**
     * Most recently selected mode for every printed group identity.
     */
    @NotNull
    private final IdentityHashMap<GroupId, PrintMode> groupModes = new IdentityHashMap<>();

    /**
     * Cached flat widths for documents whose contents cannot encounter a line command.
     */
    @NotNull
    private final IdentityHashMap<Doc, Long> flatWidths = new IdentityHashMap<>();

    /**
     * Deferred suffix commands in registration order.
     */
    @NotNull
    private final ArrayList<PrintCommand.DocCommand> suffixes = new ArrayList<>();

    /**
     * Current display column in configured width units.
     */
    private long position;

    /**
     * Whether a hard line encountered in flat mode requires the next group to be measured again.
     */
    private boolean shouldRemeasure;

    /**
     * Creates the isolated state for one already prepared print call.
     *
     * @param options the immutable printer settings
     * @param output the output state
     * @param cadence the shared cancellation cadence
     * @param propagation the completed forced-mode table
     * @throws NullPointerException if any argument is {@code null}
     */
    public PrintRun(@NotNull final PrintOptions options, @NotNull final PrintOutput output,
                    @NotNull final CancellationCadence cadence, @NotNull final BreakPropagation propagation) {
        this.options = Objects.requireNonNull(options, "options");
        this.output = Objects.requireNonNull(output, "output");
        this.cadence = Objects.requireNonNull(cadence, "cadence");
        this.propagation = Objects.requireNonNull(propagation, "propagation");
    }

    /**
     * Prints one root document in break mode with caller-owned root indentation.
     *
     * @param doc the root document
     * @param startIndent the validated starting display column and root-space count
     * @throws NullPointerException if {@code doc} is {@code null}
     * @throws IllegalStateException if the configured column measure returns a negative width
     */
    public void run(@NotNull final Doc doc, final int startIndent) {
        Objects.requireNonNull(doc, "doc");
        final ArrayDeque<PrintCommand> commands = new ArrayDeque<>();
        commands.push(new PrintCommand.DocCommand(Indentation.root(startIndent), PrintMode.BREAK, doc));
        this.position = startIndent;

        while (!commands.isEmpty()) {
            final PrintCommand command = commands.pop();
            this.cadence.step();
            switch (command) {
                case final PrintCommand.DocCommand docCommand -> this.executeDocument(commands, docCommand);
                case final PrintCommand.FillCommand fillCommand -> this.executeFill(commands, fillCommand);
                case final PrintCommand.ExitCommand exit -> this.output.exit(exit.annotation());
            }
            if (commands.isEmpty() && !this.suffixes.isEmpty()) {
                this.pushSuffixes(commands);
            }
        }
        this.output.finish();
    }

    /**
     * Executes one ordinary document command and pushes any continuation explicitly.
     *
     * @param commands the main command stack
     * @param command the popped document command
     */
    private void executeDocument(@NotNull final ArrayDeque<PrintCommand> commands,
                                 @NotNull final PrintCommand.DocCommand command) {
        final Indentation indentation = command.indentation();
        final PrintMode mode = command.mode();
        final Doc doc = command.doc();
        switch (doc) {
            case final Doc.Text text -> {
                if (!text.text().isEmpty()) {
                    this.output.text(text.text());
                    this.position += this.measure(text.text());
                }
            }
            case final Doc.Line line -> this.executeLine(commands, command, line);
            case final Doc.Concat concat -> this.pushDocuments(commands, indentation, mode, concat.parts(), 0);
            case final Doc.Group group -> this.executeGroup(commands, indentation, mode, group);
            case final Doc.Indent indent -> commands.push(new PrintCommand.DocCommand(
                    indentation.indent(this.options), mode, indent.contents()));
            case final Doc.Align align -> commands.push(new PrintCommand.DocCommand(
                    indentation.align(align.spaces(), this.options), mode, align.contents()));
            case final Doc.IfBreak ifBreak -> {
                final PrintMode selected = ifBreak.group() == null
                        ? mode : this.groupModes.getOrDefault(ifBreak.group(), PrintMode.FLAT);
                final Doc branch = selected == PrintMode.BREAK
                        ? ifBreak.breakContents() : ifBreak.flatContents();
                commands.push(new PrintCommand.DocCommand(indentation, mode, branch));
            }
            case final Doc.Fill fill -> commands.push(new PrintCommand.FillCommand(indentation, mode, fill, 0));
            case final Doc.LineSuffix suffix ->
                    this.suffixes.add(new PrintCommand.DocCommand(indentation, mode, suffix.contents()));
            case final Doc.LineSuffixBoundary _ -> {
                if (!this.suffixes.isEmpty()) {
                    commands.push(new PrintCommand.DocCommand(indentation, mode, HARD_LINE));
                }
            }
            case final Doc.BreakParent _ -> {
                // Break propagation consumed this marker before printing.
            }
            case final Doc.Annotated annotated -> {
                this.output.enter(annotated.annotation());
                commands.push(new PrintCommand.ExitCommand(annotated.annotation()));
                commands.push(new PrintCommand.DocCommand(indentation, mode, annotated.contents()));
            }
        }
    }

    /**
     * Selects and records one group's print mode.
     *
     * @param commands the main command stack, also used as fitting remainder
     * @param indentation the group's indentation
     * @param mode the enclosing command mode
     * @param group the group to choose
     */
    private void executeGroup(@NotNull final ArrayDeque<PrintCommand> commands,
                              @NotNull final Indentation indentation, @NotNull final PrintMode mode,
                              @NotNull final Doc.Group group) {
        final PrintMode selected;
        if (mode == PrintMode.FLAT && !this.shouldRemeasure) {
            selected = this.propagation.breaks(group) ? PrintMode.BREAK : PrintMode.FLAT;
        } else {
            this.shouldRemeasure = false;
            final boolean fits = !this.propagation.breaks(group)
                    && !this.cannotFitOnEmptyLine(group)
                    && this.fitsOne(new PrintCommand.DocCommand(indentation, PrintMode.FLAT, group.contents()),
                    commands.iterator(), this.options.lineWidth() - this.position, !this.suffixes.isEmpty(), false);
            selected = fits ? PrintMode.FLAT : PrintMode.BREAK;
        }
        if (group.id() != null) {
            this.groupModes.put(group.id(), selected);
        }
        commands.push(new PrintCommand.DocCommand(indentation, selected, group.contents()));
    }

    /**
     * Reports whether a group cannot fit even at the start of an empty line.
     *
     * <p>A known flat width is available only for text and structural wrappers that cannot introduce a line command.
     * Such a width is independent of the current column, so a width larger than the complete configured line cannot fit
     * in any context. The proof avoids repeatedly measuring deeply nested groups around one over-wide text run.
     *
     * @param group the unforced group being selected
     * @return {@code true} when the group cannot fit on an empty configured line
     */
    private boolean cannotFitOnEmptyLine(@NotNull final Doc.Group group) {
        return this.flatWidth(group) > this.options.lineWidth();
    }

    /**
     * Computes a capped flat width when the document contains no layout-dependent line construct.
     *
     * <p>The result is memoized by document identity for this print run. A negative result is the unknown sentinel; it
     * never proves that a group fits and merely leaves the normal fitting probe responsible for that decision.
     *
     * @param root the document to examine
     * @return the width capped one column beyond the line limit, or a negative unknown sentinel
     */
    private long flatWidth(@NotNull final Doc root) {
        final Long known = this.flatWidths.get(root);
        if (known != null) {
            return known;
        }

        final ArrayDeque<Doc> pending = new ArrayDeque<>();
        final IdentityHashMap<Doc, Boolean> opened = new IdentityHashMap<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final Doc current = pending.peek();
            if (this.flatWidths.containsKey(current)) {
                pending.pop();
                continue;
            }
            this.cadence.step();
            if (opened.put(current, Boolean.TRUE) != null) {
                this.flatWidths.put(current, this.completeFlatWidth(current));
                pending.pop();
                continue;
            }
            switch (current) {
                case final Doc.Text text -> {
                    this.flatWidths.put(text, (long) this.measure(text.text()));
                    pending.pop();
                }
                case final Doc.Concat concat -> this.pushFlatWidthChildren(pending, concat.parts());
                case final Doc.Group group -> {
                    if (this.propagation.breaks(group)) {
                        this.flatWidths.put(group, UNKNOWN_FLAT_WIDTH);
                        pending.pop();
                    } else {
                        pending.push(group.contents());
                    }
                }
                case final Doc.Indent indent -> pending.push(indent.contents());
                case final Doc.Align align -> pending.push(align.contents());
                case final Doc.Annotated annotated -> pending.push(annotated.contents());
                case final Doc.Line _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
                case final Doc.IfBreak _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
                case final Doc.Fill _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
                case final Doc.LineSuffix _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
                case final Doc.LineSuffixBoundary _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
                case final Doc.BreakParent _ -> {
                    this.flatWidths.put(current, UNKNOWN_FLAT_WIDTH);
                    pending.pop();
                }
            }
        }
        return this.flatWidths.get(root);
    }

    /**
     * Completes a structural document after every child width has been memoized.
     *
     * @param doc the opened non-leaf document
     * @return the capped known width or the unknown sentinel
     * @throws IllegalStateException if the iterative post-order traversal missed a child result
     */
    private long completeFlatWidth(@NotNull final Doc doc) {
        return switch (doc) {
            case final Doc.Concat concat -> this.sumFlatWidths(concat.parts());
            case final Doc.Group group -> this.requireFlatWidth(group.contents());
            case final Doc.Indent indent -> this.requireFlatWidth(indent.contents());
            case final Doc.Align align -> this.requireFlatWidth(align.contents());
            case final Doc.Annotated annotated -> this.requireFlatWidth(annotated.contents());
            default -> throw new IllegalStateException("flat-width traversal completed an atomic document");
        };
    }

    /**
     * Pushes child documents in reverse order for an iterative flat-width post-order traversal.
     *
     * @param pending the traversal stack
     * @param children the children in document order
     */
    private void pushFlatWidthChildren(@NotNull final ArrayDeque<Doc> pending, @NotNull final List<Doc> children) {
        for (int index = children.size() - 1; index >= 0; index--) {
            final Doc child = children.get(index);
            if (!this.flatWidths.containsKey(child)) {
                pending.push(child);
            }
        }
    }

    /**
     * Adds child widths unless an unknown width or the configured cap is reached.
     *
     * @param children the already measured children
     * @return the summed width capped one column beyond the line limit, or the unknown sentinel
     * @throws IllegalStateException if a child width is absent
     */
    private long sumFlatWidths(@NotNull final List<Doc> children) {
        long total = 0L;
        final long cap = (long) this.options.lineWidth() + 1L;
        for (final Doc child : children) {
            final long width = this.requireFlatWidth(child);
            if (width == UNKNOWN_FLAT_WIDTH) {
                return UNKNOWN_FLAT_WIDTH;
            }
            if (width >= cap - total) {
                return cap;
            }
            total += width;
        }
        return total;
    }

    /**
     * Returns one completed child width from the identity cache.
     *
     * @param doc the completed child document
     * @return the capped width or the unknown sentinel
     * @throws IllegalStateException if the child was not completed before its parent
     */
    private long requireFlatWidth(@NotNull final Doc doc) {
        final Long width = this.flatWidths.get(doc);
        if (width == null) {
            throw new IllegalStateException("flat-width traversal did not complete a child document");
        }
        return width;
    }

    /**
     * Handles one line in flat or break mode, flushing suffixes before an actual line break.
     *
     * @param commands the main command stack
     * @param command the original line command, reused after suffixes
     * @param line the line document
     */
    private void executeLine(@NotNull final ArrayDeque<PrintCommand> commands,
                             @NotNull final PrintCommand.DocCommand command, @NotNull final Doc.Line line) {
        if (command.mode() == PrintMode.FLAT && line.kind() == Doc.LineKind.SPACE) {
            this.output.space();
            this.position++;
            return;
        }
        if (command.mode() == PrintMode.FLAT && line.kind() == Doc.LineKind.SOFT) {
            return;
        }

        if (command.mode() == PrintMode.FLAT) {
            this.shouldRemeasure = true;
        }
        if (!this.suffixes.isEmpty()) {
            commands.push(command);
            this.pushSuffixes(commands);
            return;
        }
        if (line.kind() == Doc.LineKind.LITERAL) {
            this.output.newline(null);
            this.position = 0L;
        } else {
            this.output.newline(command.indentation());
            this.position = command.indentation().width(this.options.tabWidth());
        }
    }

    /**
     * Chooses flat or break modes for the next content/separator pair of a fill.
     *
     * @param commands the main command stack
     * @param command the fill continuation
     */
    private void executeFill(@NotNull final ArrayDeque<PrintCommand> commands,
                             @NotNull final PrintCommand.FillCommand command) {
        final List<Doc> parts = command.fill().parts();
        final int remainingParts = parts.size() - command.index();
        if (remainingParts == 0) {
            return;
        }

        final Doc content = parts.get(command.index());
        final boolean contentFits = this.fitsOne(
                new PrintCommand.DocCommand(command.indentation(), PrintMode.FLAT, content),
                Collections.emptyIterator(), this.options.lineWidth() - this.position,
                !this.suffixes.isEmpty(), true);
        if (remainingParts == 1) {
            final PrintMode mode = contentFits ? PrintMode.FLAT : PrintMode.BREAK;
            commands.push(new PrintCommand.DocCommand(command.indentation(), mode, content));
            return;
        }

        final Doc separator = parts.get(command.index() + 1);
        if (remainingParts == 2) {
            final PrintMode mode = contentFits ? PrintMode.FLAT : PrintMode.BREAK;
            commands.push(new PrintCommand.DocCommand(command.indentation(), mode, separator));
            commands.push(new PrintCommand.DocCommand(command.indentation(), mode, content));
            return;
        }

        commands.push(new PrintCommand.FillCommand(
                command.indentation(), command.mode(), command.fill(), command.index() + 2));
        final Doc nextContent = parts.get(command.index() + 2);
        final boolean pairFits = this.fitsThree(command.indentation(), content, separator, nextContent,
                this.options.lineWidth() - this.position, !this.suffixes.isEmpty());
        final PrintMode contentMode;
        final PrintMode separatorMode;
        if (pairFits) {
            contentMode = PrintMode.FLAT;
            separatorMode = PrintMode.FLAT;
        } else if (contentFits) {
            contentMode = PrintMode.FLAT;
            separatorMode = PrintMode.BREAK;
        } else {
            contentMode = PrintMode.BREAK;
            separatorMode = PrintMode.BREAK;
        }
        commands.push(new PrintCommand.DocCommand(command.indentation(), separatorMode, separator));
        commands.push(new PrintCommand.DocCommand(command.indentation(), contentMode, content));
    }

    /**
     * Measures one initial command followed by the live main-stack remainder.
     *
     * @param first the initial command
     * @param rest the remaining commands in pop order
     * @param remainingWidth the columns left on the line
     * @param hasSuffix whether a suffix is already pending
     * @param mustBeFlat whether any forced group makes the probe fail
     * @return {@code true} when the sequence reaches a possible break without exceeding the width
     */
    private boolean fitsOne(@NotNull final PrintCommand.DocCommand first,
                            @NotNull final Iterator<PrintCommand> rest, final long remainingWidth,
                            final boolean hasSuffix, final boolean mustBeFlat) {
        final ArrayDeque<PrintCommand> local = new ArrayDeque<>();
        local.push(first);
        return this.fits(local, rest, remainingWidth, hasSuffix, mustBeFlat);
    }

    /**
     * Measures three fill parts in flat mode without constructing a temporary concat document.
     *
     * @param indentation the common indentation
     * @param first the current content
     * @param separator the following separator
     * @param second the next content
     * @param remainingWidth the columns left on the line
     * @param hasSuffix whether a suffix is already pending
     * @return {@code true} when all three fit before a possible line break
     */
    private boolean fitsThree(@NotNull final Indentation indentation, @NotNull final Doc first,
                              @NotNull final Doc separator, @NotNull final Doc second, final long remainingWidth,
                              final boolean hasSuffix) {
        final ArrayDeque<PrintCommand> local = new ArrayDeque<>();
        local.push(new PrintCommand.DocCommand(indentation, PrintMode.FLAT, second));
        local.push(new PrintCommand.DocCommand(indentation, PrintMode.FLAT, separator));
        local.push(new PrintCommand.DocCommand(indentation, PrintMode.FLAT, first));
        return this.fits(local, Collections.emptyIterator(), remainingWidth, hasSuffix, true);
    }

    /**
     * Runs the bounded iterative fitting algorithm over a local stack and optional main-stack remainder.
     *
     * @param local commands generated within the probe
     * @param rest remaining main commands in pop order
     * @param initialRemaining the initial columns left
     * @param initialHasSuffix whether a suffix was pending before the probe
     * @param mustBeFlat whether a forced group fails the probe
     * @return {@code true} when the measured prefix fits or reaches a possible line break
     */
    private boolean fits(@NotNull final ArrayDeque<PrintCommand> local,
                         @NotNull final Iterator<PrintCommand> rest, final long initialRemaining,
                         final boolean initialHasSuffix, final boolean mustBeFlat) {
        long remaining = initialRemaining;
        boolean hasSuffix = initialHasSuffix;
        boolean pendingSpace = false;
        int count = 0;
        while (true) {
            if (remaining < 0L) {
                return false;
            }
            if (count >= FITS_COMMAND_LIMIT) {
                return false;
            }
            final PrintCommand command;
            if (!local.isEmpty()) {
                command = local.pop();
            } else if (rest.hasNext()) {
                command = rest.next();
            } else {
                return true;
            }
            if (command instanceof PrintCommand.ExitCommand) {
                continue;
            }
            count++;
            this.cadence.step();

            if (command instanceof final PrintCommand.FillCommand fillCommand) {
                this.pushDocuments(local, fillCommand.indentation(), fillCommand.mode(),
                        fillCommand.fill().parts(), fillCommand.index());
                continue;
            }

            final PrintCommand.DocCommand docCommand = (PrintCommand.DocCommand) command;
            final PrintMode mode = docCommand.mode();
            final Doc doc = docCommand.doc();
            switch (doc) {
                case final Doc.Text text -> {
                    if (!text.text().isEmpty()) {
                        if (pendingSpace) {
                            remaining--;
                            pendingSpace = false;
                        }
                        remaining -= this.measure(text.text());
                    }
                }
                case final Doc.Line line -> {
                    if (mode == PrintMode.BREAK || line.kind() == Doc.LineKind.HARD
                            || line.kind() == Doc.LineKind.LITERAL) {
                        return true;
                    }
                    if (line.kind() == Doc.LineKind.SPACE) {
                        pendingSpace = true;
                    }
                }
                case final Doc.Concat concat ->
                        this.pushDocuments(local, docCommand.indentation(), mode, concat.parts(), 0);
                case final Doc.Group group -> {
                    if (mustBeFlat && this.propagation.breaks(group)) {
                        return false;
                    }
                    final PrintMode childMode = this.propagation.breaks(group) ? PrintMode.BREAK : mode;
                    local.push(new PrintCommand.DocCommand(
                            docCommand.indentation(), childMode, group.contents()));
                }
                case final Doc.Indent indent -> local.push(new PrintCommand.DocCommand(
                        docCommand.indentation(), mode, indent.contents()));
                case final Doc.Align align -> local.push(new PrintCommand.DocCommand(
                        docCommand.indentation(), mode, align.contents()));
                case final Doc.IfBreak ifBreak -> {
                    final PrintMode selected = ifBreak.group() == null
                            ? mode : this.groupModes.getOrDefault(ifBreak.group(), PrintMode.FLAT);
                    final Doc branch = selected == PrintMode.BREAK
                            ? ifBreak.breakContents() : ifBreak.flatContents();
                    local.push(new PrintCommand.DocCommand(docCommand.indentation(), mode, branch));
                }
                case final Doc.Fill fill ->
                        this.pushDocuments(local, docCommand.indentation(), mode, fill.parts(), 0);
                case final Doc.LineSuffix _ -> hasSuffix = true;
                case final Doc.LineSuffixBoundary _ -> {
                    if (hasSuffix) {
                        return false;
                    }
                }
                case final Doc.BreakParent _ -> {
                    // Propagation has already recorded its effect.
                }
                case final Doc.Annotated annotated -> local.push(new PrintCommand.DocCommand(
                        docCommand.indentation(), mode, annotated.contents()));
            }
        }
    }

    /**
     * Pushes documents in reverse so the first requested part is popped first.
     *
     * @param commands the destination stack
     * @param indentation the common indentation
     * @param mode the common mode
     * @param docs the source parts
     * @param start the first source index to include
     */
    private void pushDocuments(@NotNull final ArrayDeque<PrintCommand> commands,
                               @NotNull final Indentation indentation, @NotNull final PrintMode mode,
                               @NotNull final List<Doc> docs, final int start) {
        for (int index = docs.size() - 1; index >= start; index--) {
            commands.push(new PrintCommand.DocCommand(indentation, mode, docs.get(index)));
        }
    }

    /**
     * Pushes registered suffixes in registration order and clears the pending list.
     *
     * @param commands the main command stack
     */
    private void pushSuffixes(@NotNull final ArrayDeque<PrintCommand> commands) {
        for (int index = this.suffixes.size() - 1; index >= 0; index--) {
            commands.push(this.suffixes.get(index));
        }
        this.suffixes.clear();
    }

    /**
     * Measures one text and rejects a broken custom strategy contract.
     *
     * @param text the non-empty text document contents
     * @return the configured non-negative width
     * @throws IllegalStateException if the strategy returns a negative value
     */
    private int measure(@NotNull final String text) {
        final ColumnWidth measure = this.options.columnWidth();
        final int width = measure.width(text);
        if (width < 0) {
            throw new IllegalStateException("column width " + measure + " returned negative width: " + width);
        }
        return width;
    }
}
