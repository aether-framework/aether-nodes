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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalState;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Maintains conditional groups, include frames, structural diagnostics, and inactive source ranges for one run.
 *
 * <p>Groups are held in one iterative stack across entered source units. A frame boundary prevents a branch or
 * terminator in one unit from consuming an opener in another. Nesting beyond
 * {@link PreprocessLimits#maxConditionalNesting()} is counted without allocating groups, reported once as
 * {@code AN0424}, and treated as inactive until its openers balance. Ending a unit reports {@code AN0423} for its open
 * groups in outermost-first order. Each {@link #apply} operation costs constant time plus one host callback;
 * {@link #exitUnit()} visits at most 65,536 groups. Engines charge preprocessing steps and poll cancellation while
 * scanning, so this structural stack performs neither operation itself.
 *
 * <h2>Skipping contract</h2>
 * While {@link #isActive()} is {@code false}, an engine passes exactly the directive lines whose names
 * {@link #classify(String)} recognizes. It uses the same recognition rules as active text: line position, introducer,
 * and opaque regions for text input, or already lexed directive tokens for token input. It consumes all other text
 * without evaluation, substitution, inclusion, or reporting; lexer diagnostics from skipped tokens are dropped. It
 * never calls {@link #enterUnit(SourceUnit)} from skipped text. This stack never invokes its host for skipped text, but
 * it still reports structural errors such as a second {@code else}, nesting overflow, and open groups at unit end.
 *
 * <p>An engine calls {@link #exitUnit()} exactly once at the end of every entered unit and copies
 * {@link #inactiveRanges()} into its report. A budget or cancellation abort may stop without exiting; open ranges and
 * end-of-unit diagnostics are then deliberately absent.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable and confined to one preprocessing session thread. A host callback must not re-enter
 * conditional processing through {@link #apply}, {@link #enterUnit(SourceUnit)}, or {@link #exitUnit()}; doing so
 * throws {@link IllegalStateException}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConditionalHost
 */
@ApiStatus.Internal
public final class ConditionalStack implements ConditionalState {

    /**
     * Stores the configured keyword spellings.
     */
    @NotNull
    private final ConditionalKeywords keywords;

    /**
     * Stores the maximum number of allocated open groups.
     */
    private final int maxConditionalNesting;

    /**
     * Stores the collector receiving structural diagnostics.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Maps each enabled spelling to its closed structural kind.
     */
    @NotNull
    private final Map<String, ConditionalDirective> classification;

    /**
     * Stores entered source-unit frames from outermost to current.
     */
    @NotNull
    private final ArrayList<Frame> frames = new ArrayList<>();

    /**
     * Stores allocated groups from outermost to innermost across all frames.
     */
    @NotNull
    private final ArrayList<Group> groups = new ArrayList<>();

    /**
     * Stores non-empty inactive ranges in their closing order.
     */
    @NotNull
    private final ArrayList<Span> inactiveRanges = new ArrayList<>();

    /**
     * Counts unallocated openers beyond the configured nesting limit.
     */
    private int overflow;

    /**
     * Stores the first overflowing opener until the overflow balances.
     */
    @Nullable
    private Span overflowOpener;

    /**
     * Stores the first overflowing opener's exact keyword.
     */
    @Nullable
    private String overflowKeyword;

    /**
     * Stores the frame that owns the current overflow.
     */
    @Nullable
    private Frame overflowFrame;

    /**
     * Stores the start of an overflow inactive range, or {@code -1} when none is open.
     */
    private int overflowRangeStart = -1;

    /**
     * Records whether the nesting diagnostic has already been emitted for this run.
     */
    private boolean nestingReported;

    /**
     * Guards against a host callback re-entering {@link #apply}.
     */
    private boolean applying;

    /**
     * Makes the public state view active while a host callback executes.
     */
    private boolean inHostCall;

    /**
     * Creates an empty stack for one preprocessing run.
     *
     * @param keywords the exact configured conditional spellings
     * @param limits the run's finite preprocessing limits
     * @param diagnostics the run's open diagnostics collector
     * @throws NullPointerException if an argument is {@code null}
     */
    public ConditionalStack(@NotNull final ConditionalKeywords keywords,
            @NotNull final PreprocessLimits limits,
            @NotNull final Diagnostics diagnostics) {
        this.keywords = Objects.requireNonNull(keywords, "keywords");
        this.maxConditionalNesting = Objects.requireNonNull(limits, "limits").maxConditionalNesting();
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        final HashMap<String, ConditionalDirective> names = new HashMap<>();
        for (final ConditionalDirective kind : ConditionalDirective.values()) {
            final String keyword = kind.keyword(keywords);
            if (keyword != null) {
                names.put(keyword, kind);
            }
        }
        this.classification = names;
    }

    /**
     * Classifies an exact, case-sensitive directive name.
     *
     * @param name the directive name to classify
     * @return the enabled conditional kind, or {@code null} for any other name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ConditionalDirective classify(@NotNull final String name) {
        return this.classification.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Enters a source-unit frame from an active region.
     *
     * <p>The new frame initially owns no groups and starts source-order validation at offset zero. Groups in enclosing
     * units remain visible to {@link #depth()} and {@link #innermostOpener()} but cannot be branched or closed from the
     * entered unit.
     *
     * @param unit the source unit entered by the engine
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if a host callback is running or the current region is inactive
     */
    public void enterUnit(@NotNull final SourceUnit unit) {
        Objects.requireNonNull(unit, "unit");
        this.rejectFrameOperationFromHostCallback();
        if (!this.isActive()) {
            throw new IllegalStateException("cannot enter a source unit from an inactive region");
        }
        this.frames.add(new Frame(unit, this.groups.size()));
    }

    /**
     * Applies one recognized conditional directive in source order.
     *
     * <p>The return value records whether the directive occupied an active context for occurrence reporting. Regular
     * openers use the activity immediately before opening, but every opener beyond the nesting limit returns
     * {@code false}. Valid branches, {@code else}, and {@code endif} use their group's parent activity; stray
     * directives use {@code true}; directives ignored during overflow use {@code false}.
     *
     * @param kind the already classified conditional form
     * @param line the recognized directive line in the current unit
     * @param resume the offset immediately after the directive's line terminator, or the unit length at end of input
     * @param host the engine adapter used only when evaluation or extra-argument handling is required
     * @return whether the directive occupied an active context
     * @throws NullPointerException if a reference argument is {@code null} or a host returns {@code null}
     * @throws IllegalArgumentException if {@code resume} is outside its allowed range, the kind is disabled, or the
     *         line's name does not match the kind
     * @throws IllegalStateException if no unit is entered, the line belongs to another frame, lines are out of source
     *         order, or a host callback re-enters conditional processing
     */
    public boolean apply(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            @Range(from = 0, to = Integer.MAX_VALUE) final int resume,
            @NotNull final ConditionalHost host) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(host, "host");
        final Frame frame = this.requireCurrentFrame("apply");
        if (this.applying) {
            throw new IllegalStateException("conditional apply cannot be re-entered from a host callback");
        }
        if (line.unit() != frame.unit) {
            throw new IllegalStateException(
                    "directive unit " + line.unit().id() + " is not current frame " + frame.unit.id());
        }
        if (resume < line.line().end() || resume > frame.unit.length()) {
            throw new IllegalArgumentException(
                    "resume " + resume + " must be between line end " + line.line().end()
                            + " and unit length " + frame.unit.length());
        }
        final String expected = kind.keyword(this.keywords);
        if (expected == null) {
            throw new IllegalArgumentException("conditional kind is not configured: " + kind);
        }
        if (!line.name().equals(expected)) {
            throw new IllegalArgumentException(
                    "directive name " + line.name() + " does not match " + kind + " keyword " + expected);
        }
        if (line.line().start() < frame.previousResume) {
            throw new IllegalStateException(
                    "directive starts at " + line.line().start() + " before previous resume " + frame.previousResume);
        }

        frame.previousResume = resume;
        this.applying = true;
        try {
            if (kind.opens()) {
                return this.open(kind, line, resume, host, frame);
            }
            if (kind.branches()) {
                return this.branch(kind, line, resume, host, frame);
            }
            return switch (kind) {
                case ELSE -> this.otherwise(line, resume, host, frame);
                case ENDIF -> this.end(line, host, frame);
                default -> throw new AssertionError("unhandled conditional kind " + kind);
            };
        } finally {
            this.inHostCall = false;
            this.applying = false;
        }
    }

    /**
     * Exits the current source unit, reporting and removing every group left open in it.
     *
     * <p>Regular groups are diagnosed outermost first. An unbalanced overflow is diagnosed once after them at its first
     * overflowing opener. Every open inactive range is closed at the unit length before the frame is removed.
     *
     * @throws IllegalStateException if a host callback is running or no unit is entered
     */
    public void exitUnit() {
        this.rejectFrameOperationFromHostCallback();
        final Frame frame = this.requireCurrentFrame("exitUnit");
        final Span end = frame.unit.span(frame.unit.length(), frame.unit.length());
        for (int index = frame.groupBase; index < this.groups.size(); index++) {
            final Group group = this.groups.get(index);
            this.reportUnterminated(group.opener, group.keyword, end);
            this.closeRange(group, frame.unit.length());
        }
        if (this.groups.size() > frame.groupBase) {
            this.groups.subList(frame.groupBase, this.groups.size()).clear();
        }
        if (this.overflow > 0) {
            this.reportUnterminated(
                    Objects.requireNonNull(this.overflowOpener, "overflowOpener"),
                    Objects.requireNonNull(this.overflowKeyword, "overflowKeyword"),
                    end);
            this.closeOverflowRange(frame.unit.length());
            this.clearOverflow();
        }
        this.frames.remove(this.frames.size() - 1);
    }

    /**
     * Returns the number of currently entered source-unit frames.
     *
     * @return the non-negative frame depth
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int frameDepth() {
        return this.frames.size();
    }

    /**
     * Returns allocated groups plus unallocated overflow nesting.
     *
     * @return the non-negative conditional depth across all frames
     */
    @Override
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int depth() {
        return this.groups.size() + this.overflow;
    }

    /**
     * Reports whether ordinary input at the current position is active.
     *
     * <p>The view is forced active while invoking a host so callback-visible state matches the active execution
     * context.
     *
     * @return {@code true} when ordinary text is processed normally
     */
    @Override
    @Contract(pure = true)
    public boolean isActive() {
        if (this.inHostCall) {
            return true;
        }
        if (this.overflow > 0) {
            return false;
        }
        return this.groups.isEmpty() || this.groups.getLast().active;
    }

    /**
     * Returns the innermost allocated opener or the first opener beyond the nesting limit.
     *
     * @return the innermost allocated opener, the first overflowing opener while overflow remains, or {@code null} at
     *         depth zero
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public Span innermostOpener() {
        if (this.overflow > 0) {
            return this.overflowOpener;
        }
        return this.groups.isEmpty() ? null : this.groups.getLast().opener;
    }

    /**
     * Returns an immutable snapshot of non-empty inactive ranges in closing order.
     *
     * @return a copied, unmodifiable range list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Span> inactiveRanges() {
        return List.copyOf(this.inactiveRanges);
    }

    /**
     * Opens a regular or overflowed group without evaluating inactive input.
     *
     * @param kind the opening form
     * @param line the opening line
     * @param resume the first offset after the line terminator
     * @param host the engine adapter
     * @param frame the current source-unit frame
     * @return activity immediately before the opener
     */
    private boolean open(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            final int resume,
            @NotNull final ConditionalHost host,
            @NotNull final Frame frame) {
        final boolean parentActive = this.isActive();
        if (this.overflow > 0) {
            this.overflow++;
            return false;
        }
        if (this.groups.size() == this.maxConditionalNesting) {
            this.overflow = 1;
            this.overflowOpener = line.nameSpan();
            this.overflowKeyword = line.name();
            this.overflowFrame = frame;
            this.overflowRangeStart = parentActive ? resume : -1;
            if (!this.nestingReported) {
                this.diagnostics.error(
                        PreprocessCodes.CONDITIONAL_NESTING_TOO_DEEP,
                        line.nameSpan(),
                        Arg.number("limit", this.maxConditionalNesting));
                this.nestingReported = true;
            }
            return false;
        }

        final boolean active = parentActive && this.evaluate(kind, line, host);
        final Group group = new Group(line.name(), line.nameSpan(), frame, parentActive, active);
        if (parentActive && !active) {
            group.rangeStart = resume;
        }
        this.groups.add(group);
        return parentActive;
    }

    /**
     * Moves the current frame's innermost group to a subsequent tested branch.
     *
     * @param kind the branch form
     * @param line the branch line
     * @param resume the first offset after the line terminator
     * @param host the engine adapter
     * @param frame the current source-unit frame
     * @return the group's parent activity, or the stray/overflow sentinel
     */
    private boolean branch(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            final int resume,
            @NotNull final ConditionalHost host,
            @NotNull final Frame frame) {
        if (this.overflow > 0) {
            return false;
        }
        final Group group = this.currentGroup(frame);
        if (group == null) {
            this.reportUnmatched(line);
            return true;
        }

        this.closeRange(group, line.line().start());
        if (group.elseSpan != null) {
            this.reportAfterElse(line, group.elseSpan);
            group.active = false;
        } else if (group.parentActive && !group.anyTaken) {
            group.active = this.evaluate(kind, line, host);
        } else {
            group.active = false;
        }
        group.anyTaken |= group.active;
        if (group.parentActive && !group.active) {
            group.rangeStart = resume;
        }
        return group.parentActive;
    }

    /**
     * Moves the current frame's innermost group to its final alternative.
     *
     * @param line the {@code else} line
     * @param resume the first offset after the line terminator
     * @param host the engine adapter
     * @param frame the current source-unit frame
     * @return the group's parent activity, or the stray/overflow sentinel
     */
    private boolean otherwise(@NotNull final DirectiveLine line,
            final int resume,
            @NotNull final ConditionalHost host,
            @NotNull final Frame frame) {
        if (this.overflow > 0) {
            return false;
        }
        final Group group = this.currentGroup(frame);
        if (group == null) {
            this.reportUnmatched(line);
            return true;
        }

        this.closeRange(group, line.line().start());
        if (group.elseSpan != null) {
            this.reportAfterElse(line, group.elseSpan);
            group.active = false;
        } else {
            group.active = group.parentActive && !group.anyTaken;
            group.elseSpan = line.nameSpan();
            if (group.parentActive && line.argument().length() > 0) {
                this.callExtraArgument(host, line);
            }
        }
        group.anyTaken |= group.active;
        if (group.parentActive && !group.active) {
            group.rangeStart = resume;
        }
        return group.parentActive;
    }

    /**
     * Closes overflow nesting or the current frame's innermost allocated group.
     *
     * @param line the {@code endif} line
     * @param host the engine adapter
     * @param frame the current source-unit frame
     * @return the group's parent activity, or the stray/overflow sentinel
     */
    private boolean end(@NotNull final DirectiveLine line,
            @NotNull final ConditionalHost host,
            @NotNull final Frame frame) {
        if (this.overflow > 0) {
            this.overflow--;
            if (this.overflow == 0) {
                this.closeOverflowRange(line.line().start());
                this.clearOverflow();
            }
            return false;
        }
        final Group group = this.currentGroup(frame);
        if (group == null) {
            this.reportUnmatched(line);
            return true;
        }

        this.groups.remove(this.groups.size() - 1);
        this.closeRange(group, line.line().start());
        if (group.parentActive && line.argument().length() > 0) {
            this.callExtraArgument(host, line);
        }
        return group.parentActive;
    }

    /**
     * Evaluates a non-empty condition only when branch selection requires it.
     *
     * @param kind the opening or branch form
     * @param line the directive line
     * @param host the engine adapter
     * @return {@code true} only when the condition selects the branch
     */
    private boolean evaluate(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            @NotNull final ConditionalHost host) {
        if (line.argument().length() == 0) {
            this.diagnostics.error(
                    PreprocessCodes.MISSING_CONDITION,
                    line.nameSpan(),
                    Arg.keyword("keyword", line.name()));
            return false;
        }

        this.inHostCall = true;
        final Condition condition;
        try {
            condition = Objects.requireNonNull(
                    kind == ConditionalDirective.IF || kind == ConditionalDirective.ELIF
                            ? host.evaluate(line)
                            : host.isDefined(line),
                    "condition");
        } finally {
            this.inHostCall = false;
        }

        if (kind == ConditionalDirective.IFNDEF || kind == ConditionalDirective.ELIFNDEF) {
            return condition instanceof Condition.False;
        }
        return condition instanceof Condition.True;
    }

    /**
     * Invokes trailing-argument handling with the callback-visible state forced active.
     *
     * @param host the engine adapter
     * @param line the line with a non-empty argument
     */
    private void callExtraArgument(@NotNull final ConditionalHost host,
            @NotNull final DirectiveLine line) {
        this.inHostCall = true;
        try {
            host.extraArgument(line);
        } finally {
            this.inHostCall = false;
        }
    }

    /**
     * Returns the innermost group only when it belongs to the current frame.
     *
     * @param frame the current frame
     * @return the current frame's innermost group, or {@code null} when none is open
     */
    @Nullable
    @Contract(pure = true)
    private Group currentGroup(@NotNull final Frame frame) {
        if (this.groups.size() == frame.groupBase) {
            return null;
        }
        final Group candidate = this.groups.getLast();
        return candidate.frame == frame ? candidate : null;
    }

    /**
     * Closes one group's open inactive range and records it when non-empty.
     *
     * @param group the group owning the range
     * @param end the exclusive source offset
     */
    private void closeRange(@NotNull final Group group, final int end) {
        if (group.rangeStart >= 0) {
            if (group.rangeStart < end) {
                this.inactiveRanges.add(group.frame.unit.span(group.rangeStart, end));
            }
            group.rangeStart = -1;
        }
    }

    /**
     * Closes the optional overflow inactive range and records it when non-empty.
     *
     * @param end the exclusive source offset
     */
    private void closeOverflowRange(final int end) {
        if (this.overflowRangeStart >= 0) {
            if (this.overflowRangeStart < end) {
                final Frame frame = Objects.requireNonNull(this.overflowFrame, "overflowFrame");
                this.inactiveRanges.add(frame.unit.span(this.overflowRangeStart, end));
            }
            this.overflowRangeStart = -1;
        }
    }

    /**
     * Clears all metadata belonging to a balanced or abandoned overflow.
     */
    private void clearOverflow() {
        this.overflow = 0;
        this.overflowOpener = null;
        this.overflowKeyword = null;
        this.overflowFrame = null;
        this.overflowRangeStart = -1;
    }

    /**
     * Reports a branch or terminator that cannot consume an opener in the current frame.
     *
     * @param line the stray directive line
     */
    private void reportUnmatched(@NotNull final DirectiveLine line) {
        this.diagnostics.error(
                PreprocessCodes.UNMATCHED_CONDITIONAL,
                line.nameSpan(),
                Arg.keyword("keyword", line.name()),
                Arg.keyword("opener", this.keywords.ifName()));
    }

    /**
     * Reports a branch after the first final alternative and identifies that first alternative.
     *
     * @param line the invalid later branch
     * @param firstElse the first final-alternative keyword span
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportAfterElse(@NotNull final DirectiveLine line, @NotNull final Span firstElse) {
        this.diagnostics.build(
                        PreprocessCodes.CONDITIONAL_AFTER_ELSE,
                        line.nameSpan(),
                        PreprocessCodes.CONDITIONAL_AFTER_ELSE.template().bind(
                                Arg.keyword("keyword", line.name()),
                                Arg.keyword("elseKeyword", this.keywords.elseName())))
                .secondary(firstElse, "the first " + this.keywords.elseName() + " is here")
                .emitError();
    }

    /**
     * Reports one group left open at a source-unit boundary.
     *
     * @param opener the opening keyword span
     * @param keyword the exact opening keyword
     * @param end the empty span at the source-unit end
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportUnterminated(@NotNull final Span opener,
            @NotNull final String keyword,
            @NotNull final Span end) {
        this.diagnostics.build(
                        PreprocessCodes.UNTERMINATED_CONDITIONAL,
                        opener,
                        PreprocessCodes.UNTERMINATED_CONDITIONAL.template().bind(
                                Arg.keyword("keyword", keyword)))
                .secondary(end, "input ends here")
                .emitError();
    }

    /**
     * Rejects a frame operation attempted while an apply call is executing a host callback.
     *
     * <p>The active state view is deliberately forced to {@code true} during callbacks, so relying on
     * {@link #isActive()} here would allow a callback to corrupt frame ownership.
     *
     * @throws IllegalStateException if a host callback is running
     */
    private void rejectFrameOperationFromHostCallback() {
        if (this.applying) {
            throw new IllegalStateException("conditional frame operations cannot be called from a host callback");
        }
    }

    /**
     * Returns the current frame or rejects a frame-dependent operation.
     *
     * @param operation the operation name used in the failure
     * @return the innermost entered frame
     * @throws IllegalStateException if no source unit is entered
     */
    @NotNull
    @Contract(pure = true)
    private Frame requireCurrentFrame(@NotNull final String operation) {
        if (this.frames.isEmpty()) {
            throw new IllegalStateException(operation + " requires an entered source unit");
        }
        return this.frames.getLast();
    }

    /**
     * Holds one entered unit's group boundary and source-order cursor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Stores the exact entered source-unit instance.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Stores the first group-stack index owned by the frame.
         */
        private final int groupBase;

        /**
         * Stores the prior directive's resume offset for source-order validation.
         */
        private int previousResume;

        /**
         * Creates an empty frame over the current shared group stack.
         *
         * @param unit the entered source unit
         * @param groupBase the first group index owned by this frame
         */
        private Frame(@NotNull final SourceUnit unit, final int groupBase) {
            this.unit = unit;
            this.groupBase = groupBase;
        }
    }

    /**
     * Holds mutable branch state for one allocated open conditional group.
     *
     * <p>One object per group keeps branch transitions constant-time while the outer stack remains iterative and
     * bounded.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Group {

        /**
         * Stores the exact configured opener keyword.
         */
        @NotNull
        private final String keyword;

        /**
         * Stores the opener keyword span used by diagnostics and state views.
         */
        @NotNull
        private final Span opener;

        /**
         * Stores the owning source-unit frame.
         */
        @NotNull
        private final Frame frame;

        /**
         * Stores whether ordinary text surrounding this group is active.
         */
        private final boolean parentActive;

        /**
         * Stores whether any branch has selected text.
         */
        private boolean anyTaken;

        /**
         * Stores whether the current branch is active.
         */
        private boolean active;

        /**
         * Stores the first final-alternative span, or {@code null} before it appears.
         */
        @Nullable
        private Span elseSpan;

        /**
         * Stores the current inactive range start, or {@code -1} when no range is open.
         */
        private int rangeStart = -1;

        /**
         * Creates a group positioned at its first branch.
         *
         * @param keyword the exact opening keyword
         * @param opener the opening keyword span
         * @param frame the owning source-unit frame
         * @param parentActive whether the surrounding region is active
         * @param active whether the first branch is active
         */
        private Group(@NotNull final String keyword,
                @NotNull final Span opener,
                @NotNull final Frame frame,
                final boolean parentActive,
                final boolean active) {
            this.keyword = keyword;
            this.opener = opener;
            this.frame = frame;
            this.parentActive = parentActive;
            this.anyTaken = active;
            this.active = active;
        }
    }
}
