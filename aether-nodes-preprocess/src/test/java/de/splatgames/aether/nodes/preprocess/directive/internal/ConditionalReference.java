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
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Objects;

/**
 * Interprets bounded conditional scripts independently of {@link ConditionalStack}.
 *
 * <p>The interpreter recursively consumes one group at a time, skips overflow to its balancing terminator with a local
 * counter, and defers end-of-unit diagnostics so open groups are reported outermost first. It shares only script values
 * and observation formatting with the driver, not transition code or mutable state. Recursion is bounded by the
 * script's 400-directive cap. The utility holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionalReference {

    /**
     * Prevents construction of the stateless reference interpreter.
     */
    private ConditionalReference() {
    }

    /**
     * Computes the expected observation for one parsed script.
     *
     * @param script the immutable bounded script
     * @return the independently interpreted observation
     * @throws NullPointerException if {@code script} is {@code null}
     */
    @NotNull
    public static Observation observe(@NotNull final ConditionalScript script) {
        Objects.requireNonNull(script, "script");
        return observe(script, script.build(SourceMap.create()));
    }

    /**
     * Computes the expected observation for one parsed script from an already materialized frame tree.
     *
     * <p>Materialization is deterministic and the reference only reads the tree, so an exhaustive table builds each
     * script once and hands the same tree to this interpreter and to
     * {@link ScriptDriver#run(ConditionalScript.BuiltFrame)}. The result is the one {@link #observe(ConditionalScript)}
     * returns.
     *
     * @param script the immutable bounded script supplying the nesting limit
     * @param root the frame tree {@code script} materialized into a fresh source map
     * @return the independently interpreted observation
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Observation observe(@NotNull final ConditionalScript script,
            @NotNull final ConditionalScript.BuiltFrame root) {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(root, "root");
        final State state = new State(script.maxConditionalNesting());
        state.processFrame(root);
        return new Observation(state.activity, state.ranges, state.diagnostics, state.hostLog, state.hostState);
    }

    /**
     * Holds one reference run's accumulators and allocated nesting depth.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class State {

        /**
         * Stores the configured allocated nesting limit.
         */
        private final int limit;

        /**
         * Stores following-body activity in processing order.
         */
        @NotNull
        private final ArrayList<Boolean> activity = new ArrayList<>();

        /**
         * Stores inactive ranges in closing order.
         */
        @NotNull
        private final ArrayList<Span> ranges = new ArrayList<>();

        /**
         * Stores compact diagnostics in emission order.
         */
        @NotNull
        private final ArrayList<String> diagnostics = new ArrayList<>();

        /**
         * Stores host callbacks in encounter order.
         */
        @NotNull
        private final ArrayList<String> hostLog = new ArrayList<>();

        /**
         * Stores callback-visible state in encounter order.
         */
        @NotNull
        private final ArrayList<String> hostState = new ArrayList<>();

        /**
         * Stores regular openers across all entered frames from outermost to innermost.
         */
        @NotNull
        private final ArrayList<OpenGroup> openers = new ArrayList<>();

        /**
         * Stores allocated open groups across all entered frames.
         */
        private int depth;

        /**
         * Records whether AN0424 has already been emitted.
         */
        private boolean nestingReported;

        /**
         * Creates an empty reference run.
         *
         * @param limit the allocated conditional nesting limit
         */
        private State(final int limit) {
            this.limit = limit;
        }

        /**
         * Processes one independently framed source unit and restores enclosing depth at its end.
         *
         * @param frame the materialized frame
         */
        private void processFrame(@NotNull final ConditionalScript.BuiltFrame frame) {
            final int baseDepth = this.depth;
            final FrameState frameState = new FrameState();
            this.processItems(frame, frameState);
            final Span end = frame.unit().span(frame.unit().length(), frame.unit().length());
            for (final OpenGroup open : frameState.openGroups) {
                this.diagnostics.add("AN0423@" + open.opener
                        + " unterminated `" + open.keyword + "` [secondary " + end + " input ends here]");
            }
            if (frameState.overflow != null) {
                this.diagnostics.add("AN0423@" + frameState.overflow.opener
                        + " unterminated `" + frameState.overflow.keyword + "` [secondary " + end
                        + " input ends here]");
            }
            this.depth = baseDepth;
            this.openers.subList(baseDepth, this.openers.size()).clear();
        }

        /**
         * Processes top-level items of one frame, where ordinary text is active.
         *
         * @param frame the materialized frame
         * @param frameState the frame-local open-group tracker
         */
        private void processItems(@NotNull final ConditionalScript.BuiltFrame frame,
                @NotNull final FrameState frameState) {
            int index = 0;
            while (index < frame.items().size()) {
                final ConditionalScript.BuiltItem item = frame.items().get(index);
                if (item instanceof ConditionalScript.BuiltInclude include) {
                    this.processFrame(include.frame());
                    index++;
                } else {
                    final ConditionalScript.BuiltDirective directive =
                            (ConditionalScript.BuiltDirective) item;
                    final ConditionalDirective kind = kind(directive);
                    if (kind.opens()) {
                        index = this.processGroup(frame, frameState, index, true);
                    } else {
                        this.unmatched(directive);
                        this.activity.add(true);
                        index++;
                    }
                }
            }
        }

        /**
         * Consumes one allocated group through its terminator or the frame end.
         *
         * @param frame the containing materialized frame
         * @param frameState the frame-local open-group tracker
         * @param openerIndex the opening directive index
         * @param parentActive whether surrounding ordinary text is active
         * @return the first item index after the group, or the frame size when unterminated
         */
        private int processGroup(@NotNull final ConditionalScript.BuiltFrame frame,
                @NotNull final FrameState frameState,
                final int openerIndex,
                final boolean parentActive) {
            final ConditionalScript.BuiltDirective opener = directive(frame, openerIndex);
            if (this.depth == this.limit) {
                return this.skipOverflow(frame, frameState, openerIndex, parentActive);
            }

            this.depth++;
            final OpenGroup marker = new OpenGroup(opener.line().nameSpan(), opener.line().name());
            frameState.openGroups.add(marker);
            this.openers.add(marker);
            boolean active = parentActive && this.evaluate(kind(opener), opener, this.depth - 1);
            boolean anyTaken = active;
            Span elseSpan = null;
            int rangeStart = parentActive && !active ? opener.resume() : -1;
            this.activity.add(active);

            int index = openerIndex + 1;
            while (index < frame.items().size()) {
                final ConditionalScript.BuiltItem item = frame.items().get(index);
                if (item instanceof ConditionalScript.BuiltInclude include) {
                    if (active) {
                        this.processFrame(include.frame());
                    }
                    index++;
                    continue;
                }

                final ConditionalScript.BuiltDirective current =
                        (ConditionalScript.BuiltDirective) item;
                final ConditionalDirective currentKind = kind(current);
                if (currentKind.opens()) {
                    index = this.processGroup(frame, frameState, index, active);
                    continue;
                }
                if (currentKind.branches()) {
                    rangeStart = this.closeRange(frame.unit(), rangeStart, current.line().line().start());
                    if (elseSpan != null) {
                        this.afterElse(current, elseSpan);
                        active = false;
                    } else if (parentActive && !anyTaken) {
                        active = this.evaluate(currentKind, current, this.depth);
                    } else {
                        active = false;
                    }
                    anyTaken |= active;
                    if (parentActive && !active) {
                        rangeStart = current.resume();
                    }
                    this.activity.add(active);
                    index++;
                    continue;
                }
                if (currentKind == ConditionalDirective.ELSE) {
                    rangeStart = this.closeRange(frame.unit(), rangeStart, current.line().line().start());
                    if (elseSpan != null) {
                        this.afterElse(current, elseSpan);
                        active = false;
                    } else {
                        active = parentActive && !anyTaken;
                        elseSpan = current.line().nameSpan();
                        if (parentActive && current.line().argument().length() > 0) {
                            this.extra(current);
                        }
                    }
                    anyTaken |= active;
                    if (parentActive && !active) {
                        rangeStart = current.resume();
                    }
                    this.activity.add(active);
                    index++;
                    continue;
                }

                rangeStart = this.closeRange(frame.unit(), rangeStart, current.line().line().start());
                this.depth--;
                frameState.openGroups.removeLast();
                this.openers.removeLast();
                if (parentActive && current.line().argument().length() > 0) {
                    this.extra(current);
                }
                this.activity.add(parentActive);
                return index + 1;
            }

            this.closeRange(frame.unit(), rangeStart, frame.unit().length());
            return frame.items().size();
        }

        /**
         * Skips one overflowed group with only a local balancing counter.
         *
         * @param frame the containing materialized frame
         * @param frameState the frame-local overflow tracker
         * @param openerIndex the first overflowing opener index
         * @param parentActive whether surrounding ordinary text is active
         * @return the first item after the balancing terminator, or frame size when unterminated
         */
        private int skipOverflow(@NotNull final ConditionalScript.BuiltFrame frame,
                @NotNull final FrameState frameState,
                final int openerIndex,
                final boolean parentActive) {
            final ConditionalScript.BuiltDirective opener = directive(frame, openerIndex);
            if (!this.nestingReported) {
                this.diagnostics.add("AN0424@" + opener.line().nameSpan()
                        + " conditional nesting too deep (limit " + this.limit + ')');
                this.nestingReported = true;
            }
            final OpenGroup marker = new OpenGroup(opener.line().nameSpan(), opener.line().name());
            frameState.overflow = marker;
            int rangeStart = parentActive ? opener.resume() : -1;
            int overflow = 1;
            this.activity.add(false);
            int index = openerIndex + 1;
            while (index < frame.items().size()) {
                final ConditionalScript.BuiltItem item = frame.items().get(index);
                if (item instanceof ConditionalScript.BuiltInclude) {
                    index++;
                    continue;
                }
                final ConditionalScript.BuiltDirective current =
                        (ConditionalScript.BuiltDirective) item;
                final ConditionalDirective currentKind = kind(current);
                if (currentKind.opens()) {
                    overflow++;
                    this.activity.add(false);
                } else if (currentKind == ConditionalDirective.ENDIF) {
                    overflow--;
                    if (overflow == 0) {
                        this.closeRange(frame.unit(), rangeStart, current.line().line().start());
                        frameState.overflow = null;
                        this.activity.add(parentActive);
                        return index + 1;
                    }
                    this.activity.add(false);
                } else {
                    this.activity.add(false);
                }
                index++;
            }
            this.closeRange(frame.unit(), rangeStart, frame.unit().length());
            return frame.items().size();
        }

        /**
         * Evaluates one condition using compact-script literal semantics.
         *
         * @param kind the opening or branch kind
         * @param directive the materialized directive
         * @param callbackDepth the state depth visible before this condition selects a branch
         * @return {@code true} only when the literal selects its branch
         */
        private boolean evaluate(@NotNull final ConditionalDirective kind,
                @NotNull final ConditionalScript.BuiltDirective directive,
                final int callbackDepth) {
            final DirectiveLine line = directive.line();
            if (line.argument().length() == 0) {
                this.diagnostics.add("AN0425@" + line.nameSpan()
                        + " `" + line.name() + "` has no condition");
                return false;
            }
            final boolean definedForm = kind != ConditionalDirective.IF && kind != ConditionalDirective.ELIF;
            this.recordHostCall(definedForm ? "defined" : "evaluate", line, callbackDepth);
            final char symbol = directive.symbol();
            final Truth truth;
            if (definedForm) {
                truth = switch (symbol) {
                    case 'D', 'd', 'p' -> Truth.TRUE;
                    case 'U', 'u', 'q' -> Truth.FALSE;
                    default -> Truth.INVALID;
                };
            } else {
                truth = switch (symbol) {
                    case 'T', 't' -> Truth.TRUE;
                    case 'F', 'f' -> Truth.FALSE;
                    default -> Truth.INVALID;
                };
            }
            if (truth == Truth.INVALID) {
                this.diagnostics.add("AN0426@" + line.argument()
                        + " invalid condition: " + line.argumentText());
                return false;
            }
            if (kind == ConditionalDirective.IFNDEF || kind == ConditionalDirective.ELIFNDEF) {
                return truth == Truth.FALSE;
            }
            return truth == Truth.TRUE;
        }

        /**
         * Records a structurally valid extra argument callback.
         *
         * @param directive the directive carrying extra text
         */
        private void extra(@NotNull final ConditionalScript.BuiltDirective directive) {
            this.recordHostCall("extra", directive.line(), this.depth);
        }

        /**
         * Records one host callback and the state contract visible during that callback.
         *
         * @param operation the host operation name
         * @param line the callback directive line
         * @param callbackDepth the visible conditional depth
         */
        private void recordHostCall(@NotNull final String operation,
                @NotNull final DirectiveLine line,
                final int callbackDepth) {
            this.hostLog.add(operation + '@' + line.line().start());
            @Nullable final Span opener = callbackDepth == 0 ? null : this.openers.get(callbackDepth - 1).opener();
            this.hostState.add("active=true depth=" + callbackDepth + " opener=" + opener);
        }

        /**
         * Records a stray branch or terminator.
         *
         * @param directive the unmatched directive
         */
        private void unmatched(@NotNull final ConditionalScript.BuiltDirective directive) {
            this.diagnostics.add("AN0421@" + directive.line().nameSpan()
                    + " `" + directive.line().name() + "` without a matching `if`");
        }

        /**
         * Records a branch after the first final alternative.
         *
         * @param directive the invalid later branch
         * @param firstElse the first final-alternative span
         */
        private void afterElse(@NotNull final ConditionalScript.BuiltDirective directive,
                @NotNull final Span firstElse) {
            this.diagnostics.add("AN0422@" + directive.line().nameSpan()
                    + " `" + directive.line().name() + "` after `else` [secondary " + firstElse
                    + " the first else is here]");
        }

        /**
         * Records and clears one non-empty inactive interval.
         *
         * @param unit the range's source unit
         * @param start the open range start, or {@code -1}
         * @param end the exclusive closing offset
         * @return {@code -1}
         */
        private int closeRange(@NotNull final SourceUnit unit, final int start, final int end) {
            if (start >= 0 && start < end) {
                this.ranges.add(unit.span(start, end));
            }
            return -1;
        }
    }

    /**
     * Stores source-local open groups for deterministic end-of-unit reporting.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FrameState {

        /**
         * Stores regular groups in opening order.
         */
        @NotNull
        private final ArrayList<OpenGroup> openGroups = new ArrayList<>();

        /**
         * Stores the first unbalanced overflow opener, if any.
         */
        @Nullable
        private OpenGroup overflow;

        /**
         * Creates an empty frame-local tracker.
         */
        private FrameState() {
        }
    }

    /**
     * Stores one opener needed for end-of-unit reporting.
     *
     * @param opener the opener keyword span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OpenGroup(@NotNull Span opener, @NotNull String keyword) {
    }

    /**
     * Represents the reference evaluator's three-valued intermediate result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Truth {

        /**
         * A selecting result.
         */
        TRUE,

        /**
         * A valid non-selecting result.
         */
        FALSE,

        /**
         * An already-diagnosed non-selecting result.
         */
        INVALID
    }

    /**
     * Returns one built directive at an index known to contain a directive.
     *
     * @param frame the containing frame
     * @param index the item index
     * @return the built directive
     */
    @NotNull
    private static ConditionalScript.BuiltDirective directive(@NotNull final ConditionalScript.BuiltFrame frame,
            final int index) {
        return (ConditionalScript.BuiltDirective) frame.items().get(index);
    }

    /**
     * Classifies one built script directive from its exact keyword.
     *
     * @param directive the built directive
     * @return the corresponding conditional kind
     */
    @NotNull
    private static ConditionalDirective kind(@NotNull final ConditionalScript.BuiltDirective directive) {
        return switch (directive.line().name()) {
            case "if" -> ConditionalDirective.IF;
            case "ifdef" -> ConditionalDirective.IFDEF;
            case "ifndef" -> ConditionalDirective.IFNDEF;
            case "elif" -> ConditionalDirective.ELIF;
            case "elifdef" -> ConditionalDirective.ELIFDEF;
            case "elifndef" -> ConditionalDirective.ELIFNDEF;
            case "else" -> ConditionalDirective.ELSE;
            case "endif" -> ConditionalDirective.ENDIF;
            default -> throw new AssertionError("unrecognized built directive " + directive.line().name());
        };
    }
}
