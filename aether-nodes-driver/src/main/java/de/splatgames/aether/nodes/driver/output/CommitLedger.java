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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.internal.CaseFold;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeMap;

/**
 * Enforces exact, case-folded, reserved, and file/directory collision rules shared by output targets.
 *
 * <p>Checking never mutates claims. A target registers the complete path set only after an empty check result, so one
 * rejected transaction cannot reserve any of its otherwise valid paths. A segment trie folds each distinct literal
 * segment once per operation and compares only segment-sized keys while walking ancestors. JVM class-output collision
 * semantics are mirrored by {@code de.splatgames.aether.nodes.jvm.output.EntryClaims}; the copies remain separate
 * because the module dependency graph does not permit sharing them. The ledger is confined to its target lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommitLedger {

    /**
     * Root of the committed folded-segment trie.
     */
    @NotNull
    private final PathNode root = new PathNode();

    /**
     * Target-specific reserved-path rule.
     */
    @NotNull
    private final ReservedPath reservedPath;

    /**
     * Normalization-aware path folder.
     */
    @NotNull
    private final PathFolder folder;

    /**
     * Creates an empty ledger with one target-specific reservation rule.
     *
     * @param reservedPath returns a rejection reason or {@code null}
     * @throws NullPointerException if {@code reservedPath} is {@code null}
     */
    CommitLedger(@NotNull final ReservedPath reservedPath) {
        this(reservedPath, CaseFold::foldPath);
    }

    /**
     * Creates an empty ledger with an observable folder for deterministic work-count tests.
     *
     * @param reservedPath returns a rejection reason or {@code null}
     * @param folder normalization-aware path folder
     * @throws NullPointerException if an argument is {@code null}
     */
    CommitLedger(@NotNull final ReservedPath reservedPath, @NotNull final PathFolder folder) {
        this.reservedPath = Objects.requireNonNull(reservedPath, "reservedPath");
        this.folder = Objects.requireNonNull(folder, "folder");
    }

    /**
     * Validates one transaction without registering any path.
     *
     * <p>File and directory spellings are compared with the same normalization-aware simple fold. Consequently,
     * {@code Foo/x.class} and {@code foo/y.class} conflict even though neither complete output name has the same fold:
     * otherwise a case-insensitive file system merges their directories while a case-sensitive one does not.
     *
     * @param jobId later job id
     * @param paths transaction paths in natural order
     * @return ordered collision and reservation diagnostics
     * @throws NullPointerException if an argument or element is {@code null}
     */
    @NotNull
    DiagnosticList check(@NotNull final String jobId, @NotNull final SortedSet<OutputPath> paths) {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(paths, "paths");
        final PathInfoFactory pathInfos = new PathInfoFactory(this.folder);
        final List<PathInfo> ordered = new ArrayList<>(paths.size());
        final PathNode transaction = new PathNode();
        for (final OutputPath path : paths) {
            final PathInfo info = pathInfos.create(path);
            ordered.add(info);
            transaction.register(info, new Claim(path, null));
        }

        final List<Diagnostic> problems = new ArrayList<>();
        for (final PathInfo info : ordered) {
            this.addPathProblems(jobId, info, transaction, problems);
        }
        return problems.isEmpty() ? DiagnosticList.empty() : DiagnosticList.of(problems);
    }

    /**
     * Adds every deterministic problem attributable to one transaction path.
     *
     * @param jobId later job id
     * @param info segmented path data
     * @param transaction complete transaction trie
     * @param problems diagnostic destination
     */
    private void addPathProblems(@NotNull final String jobId,
            @NotNull final PathInfo info,
            @NotNull final PathNode transaction,
            @NotNull final List<Diagnostic> problems) {
        final OutputPath path = info.path();
        final String reserved = this.reservedPath.reason(path);
        if (reserved != null) {
            problems.add(OutputDiagnostics.invalidPath(path, reserved));
            return;
        }
        final PathNode committedNode = this.root.find(info);
        if (committedNode != null && committedNode.claim() != null) {
            final Claim existing = Objects.requireNonNull(committedNode.claim(), "claim");
            if (existing.jobId() != null) {
                if (existing.path().equals(path)) {
                    problems.add(OutputDiagnostics.duplicate(existing.jobId(), jobId, path));
                } else {
                    problems.add(OutputDiagnostics.caseCollision(existing.path(), path));
                }
            }
        }
        final PathNode transactionNode = transaction.find(info);
        if (transactionNode != null && transactionNode.claim() != null) {
            final Claim local = Objects.requireNonNull(transactionNode.claim(), "claim");
            if (!local.path().equals(path)) {
                problems.add(OutputDiagnostics.caseCollision(local.path(), path));
            }
        }
        this.addDirectoryCaseProblems(info, transaction, problems);
        final OutputPath conflict = this.structuralConflict(info, transaction);
        if (conflict != null) {
            final boolean pathIsDirectory = path.value().length() < conflict.value().length();
            final OutputPath directory = pathIsDirectory ? path : conflict;
            final OutputPath other = pathIsDirectory ? conflict : path;
            problems.add(OutputDiagnostics.invalidPath(
                    path, other + " needs " + directory + " to be a directory"));
        }
    }

    /**
     * Detects case-only differences in proper directory segments.
     *
     * @param info segmented path data
     * @param transaction complete transaction trie
     * @param problems diagnostic destination
     */
    private void addDirectoryCaseProblems(@NotNull final PathInfo info,
            @NotNull final PathNode transaction,
            @NotNull final List<Diagnostic> problems) {
        PathNode committedNode = this.root;
        PathNode transactionNode = transaction;
        final List<PathSegment> segments = info.segments();
        for (int index = 0; index < segments.size() - 1; index++) {
            final PathSegment segment = segments.get(index);
            committedNode = committedNode == null ? null : committedNode.child(segment.fold());
            transactionNode = Objects.requireNonNull(transactionNode.child(segment.fold()), "transactionNode");
            if (committedNode != null && committedNode.directory() != null) {
                final DirectoryClaim committed = Objects.requireNonNull(committedNode.directory(), "directory");
                if (!committed.spelling().equals(segment.spelling())) {
                    problems.add(OutputDiagnostics.caseCollision(committed.path(), info.path()));
                }
            }
            if (transactionNode.directory() != null) {
                final DirectoryClaim local = Objects.requireNonNull(transactionNode.directory(), "directory");
                if (!local.spelling().equals(segment.spelling())) {
                    problems.add(OutputDiagnostics.caseCollision(local.path(), info.path()));
                }
            }
        }
    }

    /**
     * Finds one deterministic committed or same-transaction file/directory conflict.
     *
     * @param info segmented path data
     * @param transaction complete transaction trie
     * @return conflicting file path, or {@code null}
     */
    @Nullable
    private OutputPath structuralConflict(@NotNull final PathInfo info, @NotNull final PathNode transaction) {
        PathNode committedNode = this.root;
        PathNode transactionNode = transaction;
        final List<PathSegment> segments = info.segments();
        for (int index = 0; index < segments.size(); index++) {
            final PathSegment segment = segments.get(index);
            committedNode = committedNode == null ? null : committedNode.child(segment.fold());
            transactionNode = Objects.requireNonNull(transactionNode.child(segment.fold()), "transactionNode");
            if (index < segments.size() - 1) {
                if (committedNode != null && committedNode.claim() != null) {
                    return Objects.requireNonNull(committedNode.claim(), "claim").path();
                }
            }
        }
        if (committedNode != null && committedNode.directory() != null) {
            return committedNode.firstProperDescendant();
        }
        if (transactionNode.directory() != null) {
            return transactionNode.firstProperDescendant();
        }
        return null;
    }

    /**
     * Registers an accepted transaction path set.
     *
     * @param jobId claiming job id
     * @param paths accepted paths
     * @throws NullPointerException if an argument or element is {@code null}
     */
    void register(@NotNull final String jobId, @NotNull final Collection<OutputPath> paths) {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(paths, "paths");
        final PathInfoFactory pathInfos = new PathInfoFactory(this.folder);
        for (final OutputPath path : paths) {
            this.root.register(pathInfos.create(path), new Claim(path, jobId));
        }
    }

    /**
     * Registers a target-generated file before transactions begin.
     *
     * <p>The generated claim participates in file/directory and directory-spelling checks but never reports a
     * duplicate-job diagnostic. Its target-specific reservation rule rejects the file itself.
     *
     * @param path generated portable output path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    void registerGenerated(@NotNull final OutputPath path) {
        Objects.requireNonNull(path, "path");
        final PathInfoFactory pathInfos = new PathInfoFactory(this.folder);
        this.root.register(pathInfos.create(path), new Claim(path, null));
    }

    /**
     * Retains an output path as folded, independently comparable segments.
     *
     * @param path portable output path
     * @param segments literal and folded path segments in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PathInfo(@NotNull OutputPath path, @NotNull List<PathSegment> segments) {
    }

    /**
     * Retains one literal path segment with its normalization-aware fold.
     *
     * @param spelling literal segment spelling
     * @param fold normalization-aware segment fold
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PathSegment(@NotNull String spelling, @NotNull String fold) {
    }

    /**
     * Folds a transaction's distinct segments and records its literal parent decomposition.
     *
     * <p>Slash boundaries prevent NFC composition across segments. Folding each segment independently therefore has the
     * same result as folding the complete path while avoiding repeated normalization of shared prefixes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PathInfoFactory {

        /**
         * Normalization-aware path folder.
         */
        @NotNull
        private final PathFolder folder;

        /**
         * Folded segment values by literal segment spelling.
         */
        @NotNull
        private final Map<String, String> folds = new HashMap<>();

        /**
         * Literal parent decomposition for observing newly encountered prefixes.
         */
        @NotNull
        private final LiteralNode root = new LiteralNode();

        /**
         * Creates one transaction-local path-information factory.
         *
         * @param folder normalization-aware path folder
         */
        private PathInfoFactory(@NotNull final PathFolder folder) {
            this.folder = folder;
        }

        /**
         * Splits and folds one portable path without rebuilding any prefix spelling.
         *
         * @param path portable output path
         * @return immutable segmented path information
         */
        @NotNull
        private PathInfo create(@NotNull final OutputPath path) {
            final String value = path.value();
            final List<PathSegment> segments = new ArrayList<>();
            LiteralNode literalNode = this.root;
            int start = 0;
            while (start < value.length()) {
                final int end = value.indexOf('/', start);
                final boolean last = end < 0;
                final int segmentEnd = last ? value.length() : end;
                final String spelling = value.substring(start, segmentEnd);
                String fold = this.folds.get(spelling);
                if (fold == null) {
                    fold = this.folder.fold(spelling);
                    this.folds.put(spelling, fold);
                }
                segments.add(new PathSegment(spelling, fold));
                literalNode = literalNode.childOrCreate(spelling);
                if (!last && literalNode.firstParentUse()) {
                    this.folder.decomposedAncestor();
                }
                start = segmentEnd + 1;
            }
            return new PathInfo(path, List.copyOf(segments));
        }
    }

    /**
     * Represents one literal prefix while a path-information factory observes parent decomposition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LiteralNode {

        /**
         * Literal child segments.
         */
        @NotNull
        private final Map<String, LiteralNode> children = new HashMap<>();

        /**
         * Whether the prefix has appeared as a proper parent.
         */
        private boolean parentUsed;

        /**
         * Returns or constructs the node for one literal child segment.
         *
         * @param spelling literal child segment
         * @return child prefix node
         */
        @NotNull
        private LiteralNode childOrCreate(@NotNull final String spelling) {
            final LiteralNode known = this.children.get(spelling);
            if (known != null) {
                return known;
            }
            final LiteralNode created = new LiteralNode();
            this.children.put(spelling, created);
            return created;
        }

        /**
         * Marks the prefix as a parent and reports whether it was newly observed in that role.
         *
         * @return whether this is the first use as a proper parent
         */
        private boolean firstParentUse() {
            if (this.parentUsed) {
                return false;
            }
            this.parentUsed = true;
            return true;
        }
    }

    /**
     * Holds committed or transaction-local state for one folded path prefix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PathNode {

        /**
         * Child prefixes indexed by one folded segment.
         */
        @NotNull
        private final NavigableMap<String, PathNode> children = new TreeMap<>();

        /**
         * File claim at this exact folded path, if any.
         */
        @Nullable
        private Claim claim;

        /**
         * First output that makes this prefix a proper directory, if any.
         */
        @Nullable
        private DirectoryClaim directory;

        /**
         * Returns the existing child for one folded segment.
         *
         * @param fold normalization-aware segment fold
         * @return matching child, or {@code null}
         */
        @Nullable
        private PathNode child(@NotNull final String fold) {
            return this.children.get(fold);
        }

        /**
         * Returns the child for one folded segment, constructing it if needed.
         *
         * @param fold normalization-aware segment fold
         * @return existing or new child
         */
        @NotNull
        private PathNode childOrCreate(@NotNull final String fold) {
            final PathNode known = this.children.get(fold);
            if (known != null) {
                return known;
            }
            final PathNode created = new PathNode();
            this.children.put(fold, created);
            return created;
        }

        /**
         * Registers one path's exact file claim and all of its proper directory prefixes.
         *
         * @param info segmented path information
         * @param newClaim exact path claim
         */
        private void register(@NotNull final PathInfo info, @NotNull final Claim newClaim) {
            PathNode current = this;
            final List<PathSegment> segments = info.segments();
            for (int index = 0; index < segments.size(); index++) {
                final PathSegment segment = segments.get(index);
                current = current.childOrCreate(segment.fold());
                if (index < segments.size() - 1 && current.directory == null) {
                    current.directory = new DirectoryClaim(newClaim.path(), segment.spelling());
                }
            }
            if (current.claim == null) {
                current.claim = newClaim;
            }
        }

        /**
         * Finds the node for one complete segmented path.
         *
         * @param info segmented path information
         * @return matching node, or {@code null} when the path is absent
         */
        @Nullable
        private PathNode find(@NotNull final PathInfo info) {
            PathNode current = this;
            for (final PathSegment segment : info.segments()) {
                current = current.child(segment.fold());
                if (current == null) {
                    return null;
                }
            }
            return current;
        }

        /**
         * Returns the exact file claim at this prefix.
         *
         * @return exact claim, or {@code null} when the prefix is not a file
         */
        @Nullable
        private Claim claim() {
            return this.claim;
        }

        /**
         * Returns the first file below this prefix.
         *
         * @return proper-directory claim, or {@code null} when no descendant file exists
         */
        @Nullable
        private DirectoryClaim directory() {
            return this.directory;
        }

        /**
         * Finds the folded-lexical first file strictly below this prefix.
         *
         * @return first proper descendant, or {@code null} when this prefix has none
         */
        @Nullable
        private OutputPath firstProperDescendant() {
            PathNode current = this;
            while (!current.children.isEmpty()) {
                current = current.children.firstEntry().getValue();
                final Claim direct = current.claim();
                if (direct != null) {
                    return direct.path();
                }
            }
            return null;
        }
    }

    /**
     * Folds a portable path segment with the target's normalization-aware case rule.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface PathFolder {

        /**
         * Returns the normalization-aware fold of one portable path segment.
         *
         * @param path portable path segment
         * @return folded text
         */
        @NotNull
        String fold(@NotNull final String path);

        /**
         * Records construction of one newly encountered proper directory prefix.
         *
         * <p>Production folders do not observe the event. The package-local counting folder uses it to assert that a
         * deep transaction shares its ancestor decomposition instead of rebuilding every prefix for every sibling.
         */
        default void decomposedAncestor() {
        }
    }

    /**
     * Supplies a target-specific reserved-path reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ReservedPath {

        /**
         * Returns why a path is reserved.
         *
         * @param path output path under validation
         * @return reason text, or {@code null} when available
         */
        @Nullable
        String reason(@NotNull final OutputPath path);
    }

    /**
     * Retains the first committed path spelling and job id.
     *
     * @param path first path spelling
     * @param jobId first claiming job, or {@code null} for a generated file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Claim(@NotNull OutputPath path, @Nullable String jobId) {
    }

    /**
     * Retains the first output and literal segment spelling for one proper directory prefix.
     *
     * @param path first output below the directory
     * @param spelling literal final segment of the directory prefix
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DirectoryClaim(@NotNull OutputPath path, @NotNull String spelling) {
    }
}
