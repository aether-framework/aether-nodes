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

import de.splatgames.aether.nodes.format.Doc;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Computes forced group modes once by document identity before the print loop starts.
 *
 * <p>The walk enters both if-break branches and every other document container. A forced leaf marks the innermost open
 * group, and a breaking group marks its enclosing group when the group exits. Shared groups are memoized by identity;
 * ordinary containers remain occurrence-based so the result matches an unfolded document tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class BreakPropagation {

    /**
     * Completed result for every group reached from the root.
     */
    @NotNull
    private final IdentityHashMap<Doc.Group, Boolean> groupBreaks;

    /**
     * Stores one completed identity table.
     *
     * @param groupBreaks the completed group table
     */
    private BreakPropagation(@NotNull final IdentityHashMap<Doc.Group, Boolean> groupBreaks) {
        this.groupBreaks = groupBreaks;
    }

    /**
     * Walks a document iteratively and computes every reachable group's forced mode.
     *
     * @param root the root document
     * @param cadence the print call's shared cancellation cadence
     * @return a completed break-propagation table
     * @throws NullPointerException if {@code root} or {@code cadence} is {@code null}
     * @throws IllegalStateException if the internal group traversal stack becomes inconsistent
     */
    @NotNull
    public static BreakPropagation compute(@NotNull final Doc root, @NotNull final CancellationCadence cadence) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cadence, "cadence");

        final IdentityHashMap<Doc.Group, Boolean> results = new IdentityHashMap<>();
        final ArrayDeque<Visit> work = new ArrayDeque<>();
        final ArrayDeque<GroupFrame> openGroups = new ArrayDeque<>();
        work.push(new DocVisit(root));
        while (!work.isEmpty()) {
            final Visit visit = work.pop();
            cadence.step();
            if (visit instanceof final GroupExit exit) {
                final GroupFrame completed = openGroups.pop();
                if (completed.group != exit.group()) {
                    throw new IllegalStateException("group propagation stack is unbalanced");
                }
                results.put(completed.group, completed.breaks);
                if (completed.breaks && !openGroups.isEmpty()) {
                    openGroups.peek().breaks = true;
                }
                continue;
            }

            final Doc doc = ((DocVisit) visit).doc();
            switch (doc) {
                case final Doc.Text _ -> {
                    // Text cannot force a group.
                }
                case final Doc.Line line -> {
                    if (line.kind() == Doc.LineKind.HARD || line.kind() == Doc.LineKind.LITERAL) {
                        forceCurrent(openGroups);
                    }
                }
                case final Doc.Concat concat -> pushReverse(work, concat.parts());
                case final Doc.Group group -> {
                    final Boolean known = results.get(group);
                    if (known != null) {
                        if (known) {
                            forceCurrent(openGroups);
                        }
                    } else {
                        openGroups.push(new GroupFrame(group, group.shouldBreak()));
                        work.push(new GroupExit(group));
                        work.push(new DocVisit(group.contents()));
                    }
                }
                case final Doc.Indent indent -> work.push(new DocVisit(indent.contents()));
                case final Doc.Align align -> work.push(new DocVisit(align.contents()));
                case final Doc.IfBreak ifBreak -> {
                    work.push(new DocVisit(ifBreak.flatContents()));
                    work.push(new DocVisit(ifBreak.breakContents()));
                }
                case final Doc.Fill fill -> pushReverse(work, fill.parts());
                case final Doc.LineSuffix suffix -> work.push(new DocVisit(suffix.contents()));
                case final Doc.LineSuffixBoundary _ -> {
                    // A boundary forces a line only when a runtime suffix is pending.
                }
                case final Doc.BreakParent _ -> forceCurrent(openGroups);
                case final Doc.Annotated annotated -> work.push(new DocVisit(annotated.contents()));
            }
        }
        if (!openGroups.isEmpty()) {
            throw new IllegalStateException("group propagation stack did not close");
        }
        return new BreakPropagation(results);
    }

    /**
     * Reports whether a group reached during computation must break.
     *
     * @param group the reachable group identity
     * @return {@code true} when propagation forces break mode
     * @throws NullPointerException if {@code group} is {@code null}
     * @throws IllegalStateException if the group was not reached by the computed root
     */
    public boolean breaks(@NotNull final Doc.Group group) {
        Objects.requireNonNull(group, "group");
        final Boolean result = this.groupBreaks.get(group);
        if (result == null) {
            throw new IllegalStateException("group was not reached during break propagation");
        }
        return result;
    }

    /**
     * Marks the innermost group when one exists.
     *
     * @param openGroups the currently nested group frames
     */
    private static void forceCurrent(@NotNull final ArrayDeque<GroupFrame> openGroups) {
        if (!openGroups.isEmpty()) {
            openGroups.peek().breaks = true;
        }
    }

    /**
     * Pushes document children in reverse so the walk observes list order.
     *
     * @param work the pending visit stack
     * @param docs the children in encounter order
     */
    private static void pushReverse(@NotNull final ArrayDeque<Visit> work, @NotNull final List<Doc> docs) {
        for (int index = docs.size() - 1; index >= 0; index--) {
            work.push(new DocVisit(docs.get(index)));
        }
    }

    /**
     * Marks a work item as either a document visit or a group exit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Visit permits DocVisit, GroupExit {
    }

    /**
     * Holds a document that remains to be traversed.
     *
     * @param doc the document to visit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DocVisit(@NotNull Doc doc) implements Visit {
    }

    /**
     * Completes the frame for a group after its contents.
     *
     * @param group the group whose contents completed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GroupExit(@NotNull Doc.Group group) implements Visit {
    }

    /**
     * Keeps the mutable propagated bit beside the group whose subtree is currently open.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GroupFrame {

        /**
         * Group whose subtree is being traversed.
         */
        @NotNull
        private final Doc.Group group;

        /**
         * Whether this group has an explicit or propagated breaking cause.
         */
        private boolean breaks;

        /**
         * Opens one frame with the group's explicit preference.
         *
         * @param group the group entering traversal
         * @param breaks its explicit break preference
         */
        private GroupFrame(@NotNull final Doc.Group group, final boolean breaks) {
            this.group = group;
            this.breaks = breaks;
        }
    }
}
