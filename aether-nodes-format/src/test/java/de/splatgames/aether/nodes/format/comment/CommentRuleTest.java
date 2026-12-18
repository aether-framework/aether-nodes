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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the default rule and every structural context in the placement matrix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentRuleTest {

    @Test
    @DisplayName("defaults returns one shared rule that accepts the context decision")
    void defaultRuleIsSharedAndStateless() {
        final ArrayList<CommentContext> contexts = new ArrayList<>();
        final SyntaxNode root = CommentTestLanguage.parse("x = [ /*c*/ ]\n").root();
        CommentMap.build(root, CommentTestLanguage.comments(), context -> {
            contexts.add(context);
            return null;
        });
        final CommentRule first = CommentRule.defaults();
        final CommentRule second = CommentRule.defaults();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.place(contexts.getFirst()))
                        .isEqualTo(contexts.getFirst().defaultDecision()),
                () -> assertThat(first).hasToString("CommentRule.defaults()"),
                () -> assertThat(contexts.getFirst().toString())
                        .startsWith("CommentContext[COMMENT@6..11"));
    }

    @Test
    @DisplayName("default rule rejects a null context by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void defaultRuleRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> CommentRule.defaults().place(null)).withMessage("context");
    }

    @Test
    @DisplayName("captured contexts match the literal structural placement matrix")
    void contextsMatchPlacementMatrix() {
        final String[] inputs = {
                "x = [ /*c*/ ]\n",
                "x = a /*c*/ + b\n",
                "x = [\n  # c\n  a,\n]\n",
                "x = 1\n# tail\n",
                "# only\n",
                "a = 1 # c",
                "x = 1\n\n\n# c\r\n\r\ny = 2\n",
                "# head\nx = 1\n",
                "x = [a, /*c*/\n b]\n",
                "x = [a /*c*/, b]\n",
                "x=1 /*a*/ /*b*/\n"
        };
        final List<List<String>> expected = List.of(
                List.of("6..11|LIST@4..13|-|-|true|false|false|DANGLING:LIST@4..13"),
                List.of("6..11|BINARY@4..15|LITERAL@4..5|LITERAL@14..15|true|false|false|"
                        + "TRAILING:LITERAL@4..5"),
                List.of("8..11|LIST@4..18|-|LITERAL@14..15|false|true|true|LEADING:LITERAL@14..15"),
                List.of("6..12|FILE@0..13|ENTRY@0..5|-|false|true|true|TRAILING:ENTRY@0..5"),
                List.of("0..6|FILE@7..7|-|-|false|true|true|DANGLING:FILE@7..7"),
                List.of("6..9|FILE@0..9|ENTRY@0..5|-|true|false|true|TRAILING:ENTRY@0..5"),
                List.of("8..11|FILE@0..21|ENTRY@0..5|ENTRY@15..20|false|true|true|LEADING:ENTRY@15..20"),
                List.of("0..6|FILE@7..13|-|ENTRY@7..12|false|true|true|LEADING:ENTRY@7..12"),
                List.of("8..13|LIST@4..17|LITERAL@5..6|LITERAL@15..16|true|false|true|"
                        + "TRAILING:LITERAL@5..6"),
                List.of("7..12|LIST@4..16|LITERAL@5..6|LITERAL@14..15|true|false|false|"
                        + "TRAILING:LITERAL@5..6"),
                List.of(
                        "4..9|FILE@0..16|ENTRY@0..3|-|true|false|false|TRAILING:ENTRY@0..3",
                        "10..15|FILE@0..16|ENTRY@0..3|-|true|false|true|TRAILING:ENTRY@0..3"));

        for (int caseIndex = 0; caseIndex < inputs.length; caseIndex++) {
            final ArrayList<String> actual = new ArrayList<>();
            final String input = inputs[caseIndex];
            CommentMap.build(CommentTestLanguage.parse(input).root(), CommentTestLanguage.comments(), context -> {
                actual.add(summarize(context));
                return null;
            });
            assertThat(actual).as("case %s", caseIndex).isEqualTo(expected.get(caseIndex));
        }
    }

    /**
     * Renders only literal ranges, kinds and booleans from one callback context.
     *
     * @param context the captured context
     * @return a stable structural summary
     */
    @NotNull
    private static String summarize(@NotNull final CommentContext context) {
        final CommentDecision decision = context.defaultDecision();
        return context.comment().range().start() + ".." + context.comment().range().end()
                + "|" + node(context.enclosing())
                + "|" + node(context.preceding())
                + "|" + node(context.following())
                + "|" + context.isTrailingTrivia()
                + "|" + context.lineBreakBefore()
                + "|" + context.lineBreakAfter()
                + "|" + decision.placement() + ":" + node(decision.owner());
    }

    /**
     * Renders one optional node as kind and semantic range.
     *
     * @param node the node to render, or {@code null}
     * @return a stable compact descriptor
     */
    @NotNull
    private static String node(@Nullable final SyntaxNode node) {
        if (node == null) {
            return "-";
        }
        return node.kind().name() + "@" + node.range().start() + ".." + node.range().end();
    }
}
