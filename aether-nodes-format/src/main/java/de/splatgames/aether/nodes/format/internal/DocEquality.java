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
import de.splatgames.aether.nodes.format.GroupId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Implements structural document equality and hashing without using the call stack.
 *
 * <p>Every occurrence in a shared document graph is intentionally visited. This matches the cost of printing the same
 * occurrence and avoids identity-dependent memoization in deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DocEquality {

    /**
     * Initial accumulator used by every document hash.
     */
    private static final int HASH_SEED = 1;

    /**
     * Prevents construction of the stateless operation holder.
     */
    private DocEquality() {
    }

    /**
     * Compares two documents by record kind, scalar values, and ordered children.
     *
     * @param first the document receiving the equality call
     * @param second the candidate object
     * @return {@code true} when both represent the same document structure
     * @throws NullPointerException if {@code first} is {@code null}
     */
    @Contract(value = "_, null -> false", pure = true)
    public static boolean equal(@NotNull final Doc first, @Nullable final Object second) {
        Objects.requireNonNull(first, "first");
        if (first == second) {
            return true;
        }
        if (!(second instanceof final Doc other)) {
            return false;
        }

        final ArrayDeque<DocPair> work = new ArrayDeque<>();
        work.push(new DocPair(first, other));
        while (!work.isEmpty()) {
            final DocPair pair = work.pop();
            final Doc left = pair.first();
            final Doc right = pair.second();
            if (left == right) {
                continue;
            }
            if (left.getClass() != right.getClass()) {
                return false;
            }
            switch (left) {
                case final Doc.Text text -> {
                    if (!text.text().equals(((Doc.Text) right).text())) {
                        return false;
                    }
                }
                case final Doc.Line line -> {
                    if (line.kind() != ((Doc.Line) right).kind()) {
                        return false;
                    }
                }
                case final Doc.Concat concat -> {
                    if (!pushLists(work, concat.parts(), ((Doc.Concat) right).parts())) {
                        return false;
                    }
                }
                case final Doc.Group group -> {
                    final Doc.Group rightGroup = (Doc.Group) right;
                    if (group.shouldBreak() != rightGroup.shouldBreak() || group.id() != rightGroup.id()) {
                        return false;
                    }
                    work.push(new DocPair(group.contents(), rightGroup.contents()));
                }
                case final Doc.Indent indent ->
                        work.push(new DocPair(indent.contents(), ((Doc.Indent) right).contents()));
                case final Doc.Align align -> {
                    final Doc.Align rightAlign = (Doc.Align) right;
                    if (align.spaces() != rightAlign.spaces()) {
                        return false;
                    }
                    work.push(new DocPair(align.contents(), rightAlign.contents()));
                }
                case final Doc.IfBreak ifBreak -> {
                    final Doc.IfBreak rightIfBreak = (Doc.IfBreak) right;
                    if (ifBreak.group() != rightIfBreak.group()) {
                        return false;
                    }
                    work.push(new DocPair(ifBreak.flatContents(), rightIfBreak.flatContents()));
                    work.push(new DocPair(ifBreak.breakContents(), rightIfBreak.breakContents()));
                }
                case final Doc.Fill fill -> {
                    if (!pushLists(work, fill.parts(), ((Doc.Fill) right).parts())) {
                        return false;
                    }
                }
                case final Doc.LineSuffix suffix ->
                        work.push(new DocPair(suffix.contents(), ((Doc.LineSuffix) right).contents()));
                case final Doc.LineSuffixBoundary _ -> {
                    // The record kind is its whole value.
                }
                case final Doc.BreakParent _ -> {
                    // The record kind is its whole value.
                }
                case final Doc.Annotated annotated -> {
                    final Doc.Annotated rightAnnotated = (Doc.Annotated) right;
                    if (!annotated.annotation().equals(rightAnnotated.annotation())) {
                        return false;
                    }
                    work.push(new DocPair(annotated.contents(), rightAnnotated.contents()));
                }
            }
        }
        return true;
    }

    /**
     * Computes a deterministic pre-order structural hash with an explicit stack.
     *
     * @param doc the root document
     * @return a hash consistent with {@link #equal(Doc, Object)}
     * @throws NullPointerException if {@code doc} is {@code null}
     */
    @Contract(pure = true)
    public static int hash(@NotNull final Doc doc) {
        Objects.requireNonNull(doc, "doc");
        int hash = HASH_SEED;
        final ArrayDeque<Doc> work = new ArrayDeque<>();
        work.push(doc);
        while (!work.isEmpty()) {
            final Doc current = work.pop();
            switch (current) {
                case final Doc.Text text -> {
                    hash = mix(hash, 1);
                    hash = mix(hash, text.text().hashCode());
                }
                case final Doc.Line line -> {
                    hash = mix(hash, 2);
                    hash = mix(hash, line.kind().ordinal());
                }
                case final Doc.Concat concat -> {
                    hash = mix(hash, 3);
                    hash = mix(hash, concat.parts().size());
                    pushReverse(work, concat.parts());
                }
                case final Doc.Group group -> {
                    hash = mix(hash, 4);
                    hash = mix(hash, group.shouldBreak() ? 1231 : 1237);
                    hash = mix(hash, debugNameHash(group.id()));
                    work.push(group.contents());
                }
                case final Doc.Indent indent -> {
                    hash = mix(hash, 5);
                    work.push(indent.contents());
                }
                case final Doc.Align align -> {
                    hash = mix(hash, 6);
                    hash = mix(hash, align.spaces());
                    work.push(align.contents());
                }
                case final Doc.IfBreak ifBreak -> {
                    hash = mix(hash, 7);
                    hash = mix(hash, debugNameHash(ifBreak.group()));
                    work.push(ifBreak.flatContents());
                    work.push(ifBreak.breakContents());
                }
                case final Doc.Fill fill -> {
                    hash = mix(hash, 8);
                    hash = mix(hash, fill.parts().size());
                    pushReverse(work, fill.parts());
                }
                case final Doc.LineSuffix suffix -> {
                    hash = mix(hash, 9);
                    work.push(suffix.contents());
                }
                case final Doc.LineSuffixBoundary _ -> hash = mix(hash, 10);
                case final Doc.BreakParent _ -> hash = mix(hash, 11);
                case final Doc.Annotated annotated -> {
                    hash = mix(hash, 12);
                    hash = mix(hash, annotated.annotation().hashCode());
                    work.push(annotated.contents());
                }
            }
        }
        return hash;
    }

    /**
     * Pushes paired list children in reverse so their comparison remains left to right.
     *
     * @param work the pending pair stack
     * @param first the first child list
     * @param second the second child list
     * @return {@code false} when the list sizes already differ
     */
    private static boolean pushLists(@NotNull final ArrayDeque<DocPair> work, @NotNull final List<Doc> first,
                                     @NotNull final List<Doc> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = first.size() - 1; index >= 0; index--) {
            work.push(new DocPair(first.get(index), second.get(index)));
        }
        return true;
    }

    /**
     * Pushes list children in reverse for a pre-order traversal.
     *
     * @param work the pending document stack
     * @param children the children to visit in list order
     */
    private static void pushReverse(@NotNull final ArrayDeque<Doc> work, @NotNull final List<Doc> children) {
        for (int index = children.size() - 1; index >= 0; index--) {
            work.push(children.get(index));
        }
    }

    /**
     * Mixes one structural value into the deterministic accumulator.
     *
     * @param current the accumulated hash
     * @param value the next structural value
     * @return the mixed hash
     */
    private static int mix(final int current, final int value) {
        return 31 * current + value;
    }

    /**
     * Hashes a group identity without using an identity-dependent JVM value.
     *
     * @param id the optional group identity
     * @return zero for no id, otherwise the debug-name hash
     */
    private static int debugNameHash(@Nullable final GroupId id) {
        return id == null ? 0 : id.debugName().hashCode();
    }

    /**
     * Holds one pair that remains to be compared.
     *
     * @param first the left document
     * @param second the right document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DocPair(@NotNull Doc first, @NotNull Doc second) {
    }
}
