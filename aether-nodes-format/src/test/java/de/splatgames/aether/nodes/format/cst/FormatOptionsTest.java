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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.comment.CommentDecision;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies formatter option defaults, validation and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatOptionsTest {

    @Test
    @DisplayName("the builder starts with documented defaults")
    void suppliesDefaults() {
        final KindSet comments = CommentTestLanguage.comments();
        final FormatOptions options = FormatOptions.builder(comments).build();

        assertAll(
                () -> assertThat(options.print().lineWidth())
                        .isEqualTo(PrintOptions.defaults().lineWidth()),
                () -> assertThat(options.print().indentWidth())
                        .isEqualTo(PrintOptions.defaults().indentWidth()),
                () -> assertThat(options.print().lineSeparator())
                        .isEqualTo(PrintOptions.defaults().lineSeparator()),
                () -> assertThat(options.commentKinds()).isSameAs(comments),
                () -> assertThat(options.commentRule()).isSameAs(CommentRule.defaults()),
                () -> assertThat(options.maxBlankLines()).isEqualTo(1),
                () -> assertThat(options.errorPolicy()).isSameAs(SyntaxErrorPolicy.VERBATIM),
                () -> assertThat(options.verifier()).isNull());
    }

    @Test
    @DisplayName("every setter is reflected in the next snapshot")
    void appliesSetters() {
        final PrintOptions print = PrintOptions.defaults().withLineWidth(42);
        final CommentRule rule = context -> CommentDecision.leading(context.enclosing());
        final Function<String, SyntaxTree> verifier = CommentTestLanguage::parse;

        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .print(print)
                .commentRule(rule)
                .maxBlankLines(100)
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .verifyWith(verifier)
                .build();

        assertAll(
                () -> assertThat(options.print()).isSameAs(print),
                () -> assertThat(options.commentRule()).isSameAs(rule),
                () -> assertThat(options.maxBlankLines()).isEqualTo(100),
                () -> assertThat(options.errorPolicy()).isSameAs(SyntaxErrorPolicy.SKIP_FILE),
                () -> assertThat(options.verifier()).isSameAs(verifier));
    }

    @Test
    @DisplayName("zero and one hundred are accepted blank-line bounds")
    void acceptsBlankLineBounds() {
        assertAll(
                () -> assertThat(FormatOptions.builder(CommentTestLanguage.comments())
                        .maxBlankLines(0).build().maxBlankLines()).isZero(),
                () -> assertThat(FormatOptions.builder(CommentTestLanguage.comments())
                        .maxBlankLines(100).build().maxBlankLines()).isEqualTo(100));
    }

    @Test
    @DisplayName("blank-line values outside zero through one hundred are rejected with the value")
    void rejectsBlankLineValuesOutsideBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FormatOptions.builder(CommentTestLanguage.comments()).maxBlankLines(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FormatOptions.builder(CommentTestLanguage.comments()).maxBlankLines(101))
                        .withMessageContaining("101"));
    }

    @Test
    @DisplayName("reusing a builder does not change earlier snapshots")
    void snapshotsBuilderState() {
        final FormatOptions.Builder builder = FormatOptions.builder(CommentTestLanguage.comments());
        final FormatOptions first = builder.maxBlankLines(0).build();
        final FormatOptions second = builder.maxBlankLines(2).build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.maxBlankLines()).isZero(),
                () -> assertThat(second.maxBlankLines()).isEqualTo(2));
    }

    @Test
    @DisplayName("the summary is deterministic and excludes verifier implementation names")
    void rendersBoundedSummary() {
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(text -> CommentTestLanguage.parse(text))
                .build();

        assertThat(options.toString())
                .isEqualTo("FormatOptions[width=80, maxBlankLines=1, errorPolicy=VERBATIM, verify=true]");
    }

    @Test
    @DisplayName("every reference builder argument is required")
    void rejectsNullArguments() {
        final FormatOptions.Builder builder = FormatOptions.builder(CommentTestLanguage.comments());

        assertAll(
                () -> assertThatThrownBy(() -> FormatOptions.builder(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("commentKinds"),
                () -> assertThatThrownBy(() -> builder.print(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("options"),
                () -> assertThatThrownBy(() -> builder.commentRule(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("rule"),
                () -> assertThatThrownBy(() -> builder.errorPolicy(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("policy"),
                () -> assertThatThrownBy(() -> builder.verifyWith(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("parser"));
    }
}
