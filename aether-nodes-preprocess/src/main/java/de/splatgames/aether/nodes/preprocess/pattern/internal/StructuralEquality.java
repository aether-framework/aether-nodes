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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.TokenTree;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Implements stack-safe structural equality and hashing for recursive public pattern records.
 *
 * <p>Records cannot share an implementation superclass. Centralizing the walks keeps node classification, field order,
 * and hash mixing aligned while retaining record-shaped public values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StructuralEquality {

    /**
     * Distinguishes leaf hashes from group hashes.
     */
    private static final int TOKEN_LEAF = 11;

    /**
     * Distinguishes group hashes from leaf hashes.
     */
    private static final int TOKEN_GROUP = 13;

    /**
     * Distinguishes exact matcher hashes.
     */
    private static final int MATCH_EXACT = 17;

    /**
     * Distinguishes binding matcher hashes.
     */
    private static final int MATCH_BIND = 19;

    /**
     * Distinguishes delimited matcher hashes.
     */
    private static final int MATCH_DELIMITED = 23;

    /**
     * Distinguishes repetition matcher hashes.
     */
    private static final int MATCH_REPEAT = 29;

    /**
     * Distinguishes definition-copy hashes.
     */
    private static final int OUT_COPY = 31;

    /**
     * Distinguishes variable-output hashes.
     */
    private static final int OUT_VAR = 37;

    /**
     * Distinguishes repetition-output hashes.
     */
    private static final int OUT_REPEAT = 41;

    /**
     * Distinguishes delimited-output hashes.
     */
    private static final int OUT_DELIMITED = 43;

    /**
     * Prevents instantiation.
     */
    private StructuralEquality() {
    }

    /**
     * Compares one token-tree group with another object without recursive calls.
     *
     * @param root the left root
     * @param other the candidate value
     * @return {@code true} when complete token-tree structure is equal
     */
    public static boolean tokenTreeEquals(@NotNull final TokenTree.Group root,
            @Nullable final Object other) {
        if (root == other) {
            return true;
        }
        if (!(other instanceof TokenTree.Group that)) {
            return false;
        }
        final ArrayDeque<TokenTree> left = new ArrayDeque<>();
        final ArrayDeque<TokenTree> right = new ArrayDeque<>();
        left.push(root);
        right.push(that);
        while (!left.isEmpty()) {
            final TokenTree leftNode = left.pop();
            final TokenTree rightNode = right.pop();
            if (leftNode instanceof TokenTree.Leaf leftLeaf) {
                if (!(rightNode instanceof TokenTree.Leaf rightLeaf)
                        || leftLeaf.index() != rightLeaf.index()) {
                    return false;
                }
            } else {
                final TokenTree.Group leftGroup = (TokenTree.Group) leftNode;
                if (!(rightNode instanceof TokenTree.Group rightGroup)
                        || !Objects.equals(leftGroup.pair(), rightGroup.pair())
                        || leftGroup.open() != rightGroup.open()
                        || leftGroup.close() != rightGroup.close()
                        || leftGroup.children().size() != rightGroup.children().size()) {
                    return false;
                }
                for (int index = leftGroup.children().size() - 1; index >= 0; index--) {
                    left.push(leftGroup.children().get(index));
                    right.push(rightGroup.children().get(index));
                }
            }
        }
        return true;
    }

    /**
     * Hashes complete token-tree structure without recursive calls.
     *
     * @param root the tree root
     * @return a deterministic hash consistent with {@link #tokenTreeEquals(TokenTree.Group, Object)}
     */
    public static int tokenTreeHash(@NotNull final TokenTree.Group root) {
        final ArrayDeque<TokenTree> nodes = new ArrayDeque<>();
        final ArrayDeque<Boolean> expanded = new ArrayDeque<>();
        final ArrayDeque<Integer> hashes = new ArrayDeque<>();
        nodes.push(root);
        expanded.push(Boolean.FALSE);
        while (!nodes.isEmpty()) {
            final TokenTree node = nodes.pop();
            final boolean isExpanded = expanded.pop();
            if (node instanceof TokenTree.Leaf leaf) {
                hashes.push(mix(TOKEN_LEAF, leaf.index()));
            } else {
                final TokenTree.Group group = (TokenTree.Group) node;
                if (!isExpanded) {
                    nodes.push(group);
                    expanded.push(Boolean.TRUE);
                    for (final TokenTree child : group.children()) {
                        nodes.push(child);
                        expanded.push(Boolean.FALSE);
                    }
                } else {
                    int hash = mix(TOKEN_GROUP, Objects.hashCode(group.pair()));
                    hash = mix(hash, group.open());
                    hash = mix(hash, group.close());
                    hash = mix(hash, group.children().size());
                    for (int index = 0; index < group.children().size(); index++) {
                        hash = mix(hash, hashes.pop());
                    }
                    hashes.push(hash);
                }
            }
        }
        return hashes.pop();
    }

    /**
     * Compares one recursive matcher node with another object without recursive calls.
     *
     * @param root the left matcher root
     * @param other the candidate value
     * @return {@code true} when complete matcher structure is equal
     */
    public static boolean matcherEquals(@NotNull final MatcherNode root, @Nullable final Object other) {
        if (root == other) {
            return true;
        }
        if (!(other instanceof MatcherNode that)) {
            return false;
        }
        final ArrayDeque<MatcherNode> left = new ArrayDeque<>();
        final ArrayDeque<MatcherNode> right = new ArrayDeque<>();
        left.push(root);
        right.push(that);
        while (!left.isEmpty()) {
            final MatcherNode leftNode = left.pop();
            final MatcherNode rightNode = right.pop();
            if (leftNode instanceof MatcherNode.Exact leftExact) {
                if (!(rightNode instanceof MatcherNode.Exact rightExact)
                        || leftExact.kind() != rightExact.kind()
                        || !Objects.equals(leftExact.text(), rightExact.text())
                        || !Objects.equals(leftExact.site(), rightExact.site())) {
                    return false;
                }
            } else if (leftNode instanceof MatcherNode.Bind leftBind) {
                if (!(rightNode instanceof MatcherNode.Bind rightBind)
                        || !leftBind.name().equals(rightBind.name())
                        || !leftBind.fragment().equals(rightBind.fragment())
                        || !Objects.equals(leftBind.site(), rightBind.site())) {
                    return false;
                }
            } else if (leftNode instanceof MatcherNode.Delimited leftDelimited) {
                if (!(rightNode instanceof MatcherNode.Delimited rightDelimited)
                        || !Objects.equals(leftDelimited.pair(), rightDelimited.pair())
                        || !Objects.equals(leftDelimited.site(), rightDelimited.site())
                        || leftDelimited.body().size() != rightDelimited.body().size()) {
                    return false;
                }
                pushMatcherChildren(leftDelimited.body(), rightDelimited.body(), left, right);
            } else {
                final MatcherNode.Repeat leftRepeat = (MatcherNode.Repeat) leftNode;
                if (!(rightNode instanceof MatcherNode.Repeat rightRepeat)
                        || !Objects.equals(leftRepeat.separator(), rightRepeat.separator())
                        || leftRepeat.kind() != rightRepeat.kind()
                        || !Objects.equals(leftRepeat.site(), rightRepeat.site())
                        || leftRepeat.body().size() != rightRepeat.body().size()) {
                    return false;
                }
                pushMatcherChildren(leftRepeat.body(), rightRepeat.body(), left, right);
            }
        }
        return true;
    }

    /**
     * Pushes paired matcher children in reverse order for a pre-order comparison.
     *
     * @param leftChildren left child sequence
     * @param rightChildren right child sequence of the same size
     * @param left left work stack
     * @param right right work stack
     */
    private static void pushMatcherChildren(@NotNull final java.util.List<MatcherNode> leftChildren,
            @NotNull final java.util.List<MatcherNode> rightChildren,
            @NotNull final ArrayDeque<MatcherNode> left,
            @NotNull final ArrayDeque<MatcherNode> right) {
        for (int index = leftChildren.size() - 1; index >= 0; index--) {
            left.push(leftChildren.get(index));
            right.push(rightChildren.get(index));
        }
    }

    /**
     * Hashes complete matcher structure without recursive calls.
     *
     * @param root the matcher root
     * @return a deterministic hash consistent with {@link #matcherEquals(MatcherNode, Object)}
     */
    public static int matcherHash(@NotNull final MatcherNode root) {
        final ArrayDeque<MatcherNode> nodes = new ArrayDeque<>();
        final ArrayDeque<Boolean> expanded = new ArrayDeque<>();
        final ArrayDeque<Integer> hashes = new ArrayDeque<>();
        nodes.push(root);
        expanded.push(Boolean.FALSE);
        while (!nodes.isEmpty()) {
            final MatcherNode node = nodes.pop();
            final boolean isExpanded = expanded.pop();
            if (node instanceof MatcherNode.Exact exact) {
                int hash = mix(MATCH_EXACT, exact.kind().hashCode());
                hash = mix(hash, Objects.hashCode(exact.text()));
                hashes.push(mix(hash, Objects.hashCode(exact.site())));
            } else if (node instanceof MatcherNode.Bind bind) {
                int hash = mix(MATCH_BIND, bind.name().hashCode());
                hash = mix(hash, bind.fragment().hashCode());
                hashes.push(mix(hash, Objects.hashCode(bind.site())));
            } else {
                final java.util.List<MatcherNode> children;
                final int prefix;
                if (node instanceof MatcherNode.Delimited delimited) {
                    children = delimited.body();
                    int value = mix(MATCH_DELIMITED, Objects.hashCode(delimited.pair()));
                    prefix = mix(value, Objects.hashCode(delimited.site()));
                } else {
                    final MatcherNode.Repeat repeat = (MatcherNode.Repeat) node;
                    children = repeat.body();
                    int value = mix(MATCH_REPEAT, Objects.hashCode(repeat.separator()));
                    value = mix(value, repeat.kind().hashCode());
                    prefix = mix(value, Objects.hashCode(repeat.site()));
                }
                if (!isExpanded) {
                    nodes.push(node);
                    expanded.push(Boolean.TRUE);
                    for (final MatcherNode child : children) {
                        nodes.push(child);
                        expanded.push(Boolean.FALSE);
                    }
                } else {
                    int hash = mix(prefix, children.size());
                    for (int index = 0; index < children.size(); index++) {
                        hash = mix(hash, hashes.pop());
                    }
                    hashes.push(hash);
                }
            }
        }
        return hashes.pop();
    }

    /**
     * Compares one recursive transcriber node with another object without recursive calls.
     *
     * @param root the left transcriber root
     * @param other the candidate value
     * @return {@code true} when complete transcriber structure is equal
     */
    public static boolean transcriberEquals(@NotNull final TranscriberNode root, @Nullable final Object other) {
        if (root == other) {
            return true;
        }
        if (!(other instanceof TranscriberNode that)) {
            return false;
        }
        final ArrayDeque<TranscriberNode> left = new ArrayDeque<>();
        final ArrayDeque<TranscriberNode> right = new ArrayDeque<>();
        left.push(root);
        right.push(that);
        while (!left.isEmpty()) {
            final TranscriberNode leftNode = left.pop();
            final TranscriberNode rightNode = right.pop();
            if (leftNode instanceof TranscriberNode.Copy leftCopy) {
                if (!(rightNode instanceof TranscriberNode.Copy rightCopy)
                        || leftCopy.from() != rightCopy.from()
                        || leftCopy.to() != rightCopy.to()) {
                    return false;
                }
            } else if (leftNode instanceof TranscriberNode.Var leftVar) {
                if (!(rightNode instanceof TranscriberNode.Var rightVar)
                        || !leftVar.name().equals(rightVar.name())
                        || !Objects.equals(leftVar.site(), rightVar.site())) {
                    return false;
                }
            } else if (leftNode instanceof TranscriberNode.RepeatOut leftRepeat) {
                if (!(rightNode instanceof TranscriberNode.RepeatOut rightRepeat)
                        || !Objects.equals(leftRepeat.separator(), rightRepeat.separator())
                        || !Objects.equals(leftRepeat.site(), rightRepeat.site())
                        || leftRepeat.body().size() != rightRepeat.body().size()) {
                    return false;
                }
                pushTranscriberChildren(leftRepeat.body(), rightRepeat.body(), left, right);
            } else {
                final TranscriberNode.DelimitedOut leftDelimited = (TranscriberNode.DelimitedOut) leftNode;
                if (!(rightNode instanceof TranscriberNode.DelimitedOut rightDelimited)
                        || leftDelimited.open() != rightDelimited.open()
                        || leftDelimited.close() != rightDelimited.close()
                        || leftDelimited.body().size() != rightDelimited.body().size()) {
                    return false;
                }
                pushTranscriberChildren(leftDelimited.body(), rightDelimited.body(), left, right);
            }
        }
        return true;
    }

    /**
     * Pushes paired transcriber children in reverse order for a pre-order comparison.
     *
     * @param leftChildren left child sequence
     * @param rightChildren right child sequence of the same size
     * @param left left work stack
     * @param right right work stack
     */
    private static void pushTranscriberChildren(@NotNull final java.util.List<TranscriberNode> leftChildren,
            @NotNull final java.util.List<TranscriberNode> rightChildren,
            @NotNull final ArrayDeque<TranscriberNode> left,
            @NotNull final ArrayDeque<TranscriberNode> right) {
        for (int index = leftChildren.size() - 1; index >= 0; index--) {
            left.push(leftChildren.get(index));
            right.push(rightChildren.get(index));
        }
    }

    /**
     * Hashes complete transcriber structure without recursive calls.
     *
     * @param root the transcriber root
     * @return a deterministic hash consistent with {@link #transcriberEquals(TranscriberNode, Object)}
     */
    public static int transcriberHash(@NotNull final TranscriberNode root) {
        final ArrayDeque<TranscriberNode> nodes = new ArrayDeque<>();
        final ArrayDeque<Boolean> expanded = new ArrayDeque<>();
        final ArrayDeque<Integer> hashes = new ArrayDeque<>();
        nodes.push(root);
        expanded.push(Boolean.FALSE);
        while (!nodes.isEmpty()) {
            final TranscriberNode node = nodes.pop();
            final boolean isExpanded = expanded.pop();
            if (node instanceof TranscriberNode.Copy copy) {
                hashes.push(mix(mix(OUT_COPY, copy.from()), copy.to()));
            } else if (node instanceof TranscriberNode.Var variable) {
                hashes.push(mix(mix(OUT_VAR, variable.name().hashCode()), Objects.hashCode(variable.site())));
            } else {
                final java.util.List<TranscriberNode> children;
                final int prefix;
                if (node instanceof TranscriberNode.RepeatOut repeat) {
                    children = repeat.body();
                    int value = mix(OUT_REPEAT, Objects.hashCode(repeat.separator()));
                    prefix = mix(value, Objects.hashCode(repeat.site()));
                } else {
                    final TranscriberNode.DelimitedOut delimited = (TranscriberNode.DelimitedOut) node;
                    children = delimited.body();
                    prefix = mix(mix(OUT_DELIMITED, delimited.open()), delimited.close());
                }
                if (!isExpanded) {
                    nodes.push(node);
                    expanded.push(Boolean.TRUE);
                    for (final TranscriberNode child : children) {
                        nodes.push(child);
                        expanded.push(Boolean.FALSE);
                    }
                } else {
                    int hash = mix(prefix, children.size());
                    for (int index = 0; index < children.size(); index++) {
                        hash = mix(hash, hashes.pop());
                    }
                    hashes.push(hash);
                }
            }
        }
        return hashes.pop();
    }

    /**
     * Mixes one ordered hash component.
     *
     * @param current the accumulated hash
     * @param value the next component
     * @return the mixed hash
     */
    private static int mix(final int current, final int value) {
        return 31 * current + value;
    }
}
