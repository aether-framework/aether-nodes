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

package de.splatgames.aether.nodes.jvm.output;

import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tracks portable output paths in a segment trie and rejects ambiguous or structural collisions.
 *
 * <p>The collision rules mirror {@code de.splatgames.aether.nodes.driver.output.CommitLedger}, and segment folding
 * mirrors {@code de.splatgames.aether.nodes.driver.internal.CaseFold}. The copies intentionally remain aligned because
 * the JVM module cannot depend on the driver module. Instances are mutable and confined to an output's private lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryClaims {

    /**
     * Folded spelling of the generated manifest's first segment.
     */
    @NotNull
    private static final String MANIFEST_DIRECTORY_FOLD = "meta-inf";

    /**
     * Folded spelling of the generated manifest's file segment.
     */
    @NotNull
    private static final String MANIFEST_FILE_FOLD = "manifest.mf";

    /**
     * Root of the segment trie.
     */
    @NotNull
    private final Node root;

    /**
     * Whether the generated manifest reservation is active.
     */
    private boolean generatedManifest;

    /**
     * Creates an empty path ledger.
     */
    EntryClaims() {
        this.root = new Node("", "");
    }

    /**
     * Creates a ledger whose generated manifest is already claimed and reserved.
     *
     * @return new ledger containing {@code META-INF/MANIFEST.MF}
     */
    @NotNull
    static EntryClaims withGeneratedManifest() {
        final EntryClaims claims = new EntryClaims();
        final List<Segment> segments = segments("META-INF/MANIFEST.MF");
        final Node manifest = claims.register("META-INF/MANIFEST.MF", segments);
        manifest.reserved = true;
        claims.generatedManifest = true;
        return claims;
    }

    /**
     * Checks one path without registering it.
     *
     * @param path validated portable relative path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path conflicts with an earlier claim
     */
    void check(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        check(path, segments(path));
    }

    /**
     * Checks and then registers one path.
     *
     * @param path validated portable relative path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path conflicts with an earlier claim
     */
    void claim(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final List<Segment> pathSegments = segments(path);
        check(path, pathSegments);
        register(path, pathSegments);
    }

    /**
     * Applies reservation and trie collision rules to pre-folded segments.
     *
     * @param path complete original path
     * @param pathSegments original and folded segments
     * @throws IllegalArgumentException if a claim prevents the path
     */
    private void check(@NotNull final String path, @NotNull final List<Segment> pathSegments) {
        if (this.generatedManifest && isManifestOrDescendant(pathSegments)) {
            throw reserved(path);
        }
        Node node = this.root;
        final int last = pathSegments.size() - 1;
        for (int index = 0; index < last; index++) {
            final Segment segment = pathSegments.get(index);
            final Node child = node.children.get(segment.fold());
            if (child == null) {
                return;
            }
            if (child.file) {
                if (child.reserved) {
                    throw reserved(path);
                }
                throw new IllegalArgumentException(
                        "path \"" + path + "\" lies below the file \"" + child.firstPath + "\"");
            }
            if (!child.spelling.equals(segment.spelling())) {
                throw new IllegalArgumentException(
                        "path \"" + path + "\" conflicts by letter case with \"" + child.firstPath
                                + "\" in directory \"" + child.spelling + "\"");
            }
            node = child;
        }

        final Segment segment = pathSegments.get(last);
        final Node child = node.children.get(segment.fold());
        if (child == null) {
            return;
        }
        if (!child.file) {
            throw new IllegalArgumentException(
                    "path \"" + path + "\" is a directory of \"" + child.firstPath + "\"");
        }
        if (child.reserved) {
            throw reserved(path);
        }
        if (child.spelling.equals(segment.spelling())) {
            throw new IllegalArgumentException("path \"" + path + "\" was already written");
        }
        throw new IllegalArgumentException(
                "path \"" + path + "\" conflicts by letter case with \"" + child.firstPath + "\"");
    }

    /**
     * Inserts pre-folded segments after conflict checking and returns the file node.
     *
     * @param path complete original path
     * @param pathSegments original and folded segments
     * @return terminal file node
     */
    @NotNull
    private Node register(@NotNull final String path, @NotNull final List<Segment> pathSegments) {
        Node node = this.root;
        for (int index = 0; index < pathSegments.size(); index++) {
            final Segment segment = pathSegments.get(index);
            Node child = node.children.get(segment.fold());
            if (child == null) {
                child = new Node(segment.spelling(), path);
                node.children.put(segment.fold(), child);
            }
            if (index == pathSegments.size() - 1) {
                child.file = true;
            }
            node = child;
        }
        return node;
    }

    /**
     * Reports whether the path names the generated manifest or lies beneath it.
     *
     * @param pathSegments folded path segments
     * @return whether the reserved two-segment prefix matches
     */
    private static boolean isManifestOrDescendant(@NotNull final List<Segment> pathSegments) {
        return pathSegments.size() >= 2
                && MANIFEST_DIRECTORY_FOLD.equals(pathSegments.get(0).fold())
                && MANIFEST_FILE_FOLD.equals(pathSegments.get(1).fold());
    }

    /**
     * Builds the stable generated-manifest reservation failure.
     *
     * @param path rejected path
     * @return exception to throw
     */
    @NotNull
    private static IllegalArgumentException reserved(@NotNull final String path) {
        return new IllegalArgumentException(
                "path \"" + path + "\" is reserved for the generated META-INF/MANIFEST.MF");
    }

    /**
     * Splits and folds each segment exactly once without a regular-expression array.
     *
     * @param path validated portable relative path
     * @return original and folded segments in path order
     */
    @NotNull
    private static List<Segment> segments(@NotNull final String path) {
        final List<Segment> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= path.length(); index++) {
            if (index == path.length() || path.charAt(index) == '/') {
                final String spelling = path.substring(start, index);
                result.add(new Segment(spelling, fold(spelling)));
                start = index + 1;
            }
        }
        return result;
    }

    /**
     * Applies NFC normalization followed by upper-then-lower simple folding to one segment.
     *
     * @param segment original segment spelling
     * @return normalized simple-folded spelling
     */
    @NotNull
    private static String fold(@NotNull final String segment) {
        final String normalized = Normalizer.normalize(segment, Normalizer.Form.NFC);
        final StringBuilder folded = new StringBuilder(normalized.length());
        for (int offset = 0; offset < normalized.length();) {
            final int codePoint = normalized.codePointAt(offset);
            folded.appendCodePoint(Character.toLowerCase(Character.toUpperCase(codePoint)));
            offset += Character.charCount(codePoint);
        }
        return folded.toString();
    }

    /**
     * Retains one original segment and its normalization-aware simple fold.
     *
     * @param spelling original segment spelling
     * @param fold folded lookup key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Segment(@NotNull String spelling, @NotNull String fold) {
    }

    /**
     * Stores one segment claim and its descendants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Original spelling first used for the segment.
         */
        @NotNull
        private final String spelling;

        /**
         * Complete original path that first established the node.
         */
        @NotNull
        private final String firstPath;

        /**
         * Children keyed only for lookup by folded segment.
         */
        @NotNull
        private final Map<String, Node> children = new HashMap<>();

        /**
         * Whether the node is a complete file claim.
         */
        private boolean file;

        /**
         * Whether the file is generated and reserved.
         */
        private boolean reserved;

        /**
         * Creates one directory or eventual file node.
         *
         * @param spelling original segment spelling
         * @param firstPath complete path that established the node
         */
        private Node(@NotNull final String spelling, @NotNull final String firstPath) {
            this.spelling = spelling;
            this.firstPath = firstPath;
        }
    }
}
