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

package de.splatgames.aether.nodes.format.comment;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Customizes syntax comment ownership during {@link CommentMap#build}.
 *
 * <p>A rule may override selected comments and return {@code null} for the standard placement. A returned owner must be
 * the build root or one of its descendants; an owner outside that subtree causes {@link CommentMap#build} to reject the
 * decision. Exceptions from a rule propagate unchanged. Implementations define their own thread-safety; a build calls
 * its rule sequentially in document order.
 *
 * <p>The following rule keeps an own-line tail comment dangling on its enclosure:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=commentRuleDangling :
 * final String text = "port = 80\n# tail\n";
 * final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
 * final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
 *         .filter(SyntaxKind::isComment)
 *         .toList());
 * final CommentRule keepTailInside = context ->
 *         context.following() == null && context.lineBreakBefore()
 *                 ? CommentDecision.dangling(context.enclosing()) : null;
 * final CommentMap comments = CommentMap.build(tree.root(), commentKinds, keepTailInside);
 * return comments.all().stream()
 *         .map(comment -> comment.placement() + " " + comment.owner().kind().name())
 *         .collect(Collectors.joining("\n"));
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentContext
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface CommentRule {

    /**
     * Chooses the placement for one comment.
     *
     * @param context the immutable comment and neighbour facts
     * @return an override decision, or {@code null} to accept {@link CommentContext#defaultDecision()}
     */
    @Nullable
    CommentDecision place(@NotNull final CommentContext context);

    /**
     * Returns the shared rule that accepts every default decision.
     *
     * <p>The returned stateless instance is immutable and thread-safe.
     *
     * @return the shared default rule
     */
    @NotNull
    @Contract(pure = true)
    static CommentRule defaults() {
        return DefaultCommentRule.INSTANCE;
    }
}
