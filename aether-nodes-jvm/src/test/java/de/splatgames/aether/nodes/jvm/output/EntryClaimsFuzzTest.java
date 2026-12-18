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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-checks trie collision decisions against a pairwise reference over bounded fuzz paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntryClaimsFuzzTest {

    /**
     * Alphabet containing separators, normalization pairs, and simple-fold edge cases.
     */
    @NotNull
    private static final List<String> ALPHABET = List.of("a", "A", "b", "/", ".", "é", "é", "K", "k");

    @FuzzTest
    void matchesPairwiseReference(@NotNull final FuzzedDataProvider data) {
        run(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("committed seeds reach empty, file-case, directory-case, and nested conflict shapes")
    void committedSeedsReachIntendedShapes() throws IOException {
        final byte[] empty = seed("empty");
        final byte[] casePair = seed("case-pair");
        final byte[] directoryCase = seed("dir-case");
        final byte[] nested = seed("nested");

        assertThat(decode(empty)).isEmpty();
        assertThat(decode(casePair)).containsExactly("a", "A");
        assertThat(decode(directoryCase)).containsExactly("A/a", "a/b");
        assertThat(decode(nested)).containsExactly("a", "a/b");
        assertThat(referenceConflict("A", List.of("a"))).isTrue();
        assertThat(referenceConflict("a/b", List.of("A/a"))).isTrue();
        assertThat(referenceConflict("a/b", List.of("a"))).isTrue();

        run(empty);
        run(casePair);
        run(directoryCase);
        run(nested);
    }

    /**
     * Runs the production ledger and pairwise oracle over one raw fuzz payload.
     *
     * @param bytes raw fuzz bytes
     */
    private static void run(@NotNull final byte[] bytes) {
        final EntryClaims claims = new EntryClaims();
        final List<String> accepted = new ArrayList<>();
        for (final String path : decode(bytes)) {
            if (EntryPaths.violation(path, EntryPaths.MAX_RESOURCE_UNITS) != null) {
                continue;
            }
            final boolean expectedConflict = referenceConflict(path, accepted);
            final boolean actualConflict = claimRejected(claims, path);
            assertThat(actualConflict)
                    .as("claim decision for %s after %s", path, accepted)
                    .isEqualTo(expectedConflict);
            if (!actualConflict) {
                accepted.add(path);
            }
        }
    }

    /**
     * Claims a path and reports whether the production ledger rejected it.
     *
     * @param claims production ledger
     * @param path validated path
     * @return whether claiming threw {@link IllegalArgumentException}
     */
    private static boolean claimRejected(@NotNull final EntryClaims claims, @NotNull final String path) {
        try {
            claims.claim(path);
            return false;
        } catch (final IllegalArgumentException _) {
            return true;
        }
    }

    /**
     * Decodes up to 32 bounded paths from a stable front-to-back byte adapter.
     *
     * @param bytes raw fuzz bytes
     * @return decoded path list
     */
    @NotNull
    private static List<String> decode(@NotNull final byte[] bytes) {
        if (bytes.length == 0) {
            return List.of();
        }
        int offset = 0;
        final int count = Byte.toUnsignedInt(bytes[offset++]) % 33;
        final List<String> paths = new ArrayList<>(count);
        for (int pathIndex = 0; pathIndex < count && offset < bytes.length; pathIndex++) {
            final int length = Byte.toUnsignedInt(bytes[offset++]) % 65;
            final StringBuilder path = new StringBuilder(length);
            for (int characterIndex = 0; characterIndex < length && offset < bytes.length; characterIndex++) {
                path.append(ALPHABET.get(Byte.toUnsignedInt(bytes[offset++]) % ALPHABET.size()));
            }
            paths.add(path.toString());
        }
        return paths;
    }

    /**
     * Computes the naive pairwise conflict decision against accepted paths.
     *
     * @param candidate path under consideration
     * @param accepted earlier accepted paths
     * @return whether any exact, folded, structural, or directory-case conflict exists
     */
    private static boolean referenceConflict(@NotNull final String candidate,
            @NotNull final List<String> accepted) {
        final String candidateFold = fold(candidate);
        final String[] candidateSegments = candidate.split("/", -1);
        for (final String previous : accepted) {
            final String previousFold = fold(previous);
            if (candidateFold.equals(previousFold)
                    || isProperPrefix(candidateFold, previousFold)
                    || isProperPrefix(previousFold, candidateFold)) {
                return true;
            }
            final String[] previousSegments = previous.split("/", -1);
            final int directories = Math.min(candidateSegments.length, previousSegments.length) - 1;
            for (int index = 0; index < directories; index++) {
                if (fold(candidateSegments[index]).equals(fold(previousSegments[index]))
                        && !candidateSegments[index].equals(previousSegments[index])) {
                    return true;
                }
                if (!fold(candidateSegments[index]).equals(fold(previousSegments[index]))) {
                    break;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether one folded path is a proper segment prefix of another.
     *
     * @param prefix possible ancestor path
     * @param path possible descendant path
     * @return whether {@code path} lies below {@code prefix}
     */
    private static boolean isProperPrefix(@NotNull final String prefix, @NotNull final String path) {
        return path.length() > prefix.length()
                && path.startsWith(prefix)
                && path.charAt(prefix.length()) == '/';
    }

    /**
     * Applies NFC upper-then-lower simple folding for the reference oracle.
     *
     * @param text original path or segment
     * @return normalized folded text
     */
    @NotNull
    private static String fold(@NotNull final String text) {
        final String normalized = Normalizer.normalize(text, Normalizer.Form.NFC);
        final StringBuilder result = new StringBuilder(normalized.length());
        for (int offset = 0; offset < normalized.length();) {
            final int codePoint = normalized.codePointAt(offset);
            result.appendCodePoint(Character.toLowerCase(Character.toUpperCase(codePoint)));
            offset += Character.charCount(codePoint);
        }
        return result.toString();
    }

    /**
     * Reads one committed seed without loading Jazzer's driver implementation.
     *
     * @param name seed file name
     * @return complete seed bytes
     * @throws IOException if the seed cannot be read
     */
    private static byte @NotNull [] seed(@NotNull final String name) throws IOException {
        final String resource = "/de/splatgames/aether/nodes/jvm/output/EntryClaimsFuzzTestInputs/"
                + "matchesPairwiseReference/" + name;
        try (InputStream input = EntryClaimsFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing seed " + resource);
            }
            return input.readAllBytes();
        }
    }
}
