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

package de.splatgames.aether.nodes.examples.snippets.format;

import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentDecision;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.examples.lines.LineConfigLanguage;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Supplies complete comment placement, rule customization and verification examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CommentSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CommentSnippets() {
    }

    /**
     * Builds a map and lists each comment's placement, owner kind and exact text.
     *
     * @return placements in comment document order
     */
    @NotNull
    public static String commentMapBuild() {
        // @formatter:off
        // @start region="commentMapBuild"
        final String text = "# port\nport = 80\n# http\n";
        final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
        final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
                .filter(SyntaxKind::isComment)
                .toList());
        final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
        return comments.all().stream()
                .map(comment -> comment.placement() + " " + comment.owner().kind().name() + " " + comment.text())
                .collect(Collectors.joining("\n"));
        // @end
        // @formatter:on
    }

    /**
     * Keeps an own-line tail comment dangling on its enclosure.
     *
     * @return the customized role and owner kind
     */
    @NotNull
    public static String commentRuleDangling() {
        // @formatter:off
        // @start region="commentRuleDangling"
        final String text = "port = 80\n# tail\n";
        final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
        final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
                .filter(SyntaxKind::isComment)
                .toList());
        final CommentRule keepTailInside = context ->
                context.following() == null && context.lineBreakBefore()
                        ? CommentDecision.dangling(context.enclosing()) : null;
        final CommentMap comments = CommentMap.build(tree.root(), commentKinds, keepTailInside);
        return comments.all().stream()
                .map(comment -> comment.placement() + " " + comment.owner().kind().name())
                .collect(Collectors.joining("\n"));
        // @end
        // @formatter:on
    }

    /**
     * Verifies an inert document and renders dropped-comment problems.
     *
     * @return problem codes and messages in comment order
     */
    @NotNull
    public static String commentVerifyDropped() {
        // @formatter:off
        // @start region="commentVerifyDropped"
        final String text = "# port\nport = 80\n";
        final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
        final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
                .filter(SyntaxKind::isComment)
                .toList());
        final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
        return comments.verifyEmitted(Docs.text("port = 80")).stream()
                .map(problem -> problem.code().id() + " " + problem.message())
                .collect(Collectors.joining("\n"));
        // @end
        // @formatter:on
    }
}
