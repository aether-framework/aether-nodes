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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.KindSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies combinator construction validation, ownership and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorsTest {

    @Test
    @DisplayName("factories reject null arguments with parameter names")
    @SuppressWarnings({"unchecked", "varargs"})
    void rejectsNullFactoryArguments() {
        final Syntax<String>[] alternatives = new Syntax[]{null};
        final Syntax<Long> number = Combinators.text(kind(TK.NUMBER)).map(Long::parseLong);
        final ExpressionFixture.LongValues values = new ExpressionFixture.LongValues();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Combinators.token(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> Combinators.text(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.contextual(null, "get", kind(TK.GET)))
                        .withMessage("identifier"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.IDENT), null, kind(TK.GET)))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.IDENT), "get", null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.anyOf((Syntax<String>) null))
                        .withMessage("first"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.anyOf(Combinators.text(kind(TK.IDENT)),
                                        (Syntax<String>[]) null))
                        .withMessage("rest"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.anyOf(Combinators.text(kind(TK.IDENT)), alternatives))
                        .withMessage("rest[0]"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.attemptAnyOf((Syntax<String>) null))
                        .withMessage("first"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.attemptAnyOf(Combinators.text(kind(TK.IDENT)),
                                        (Syntax<String>[]) null))
                        .withMessage("rest"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.attemptAnyOf(Combinators.text(kind(TK.IDENT)), alternatives))
                        .withMessage("rest[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> Combinators.ref(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.expression(null, number, values))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.expression(ExpressionFixture.TABLE, null, values))
                        .withMessage("atom"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.expression(ExpressionFixture.TABLE, number, null))
                        .withMessage("values"),
                () -> assertThatNullPointerException().isThrownBy(() -> Combinators.custom(null, parser -> null))
                        .withMessage("first"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Combinators.custom(KindSet.of(kind(TK.IDENT)), null))
                        .withMessage("parse"));
    }

    @Test
    @DisplayName("optional syntax methods reject null arguments with parameter names")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullOptionalSyntaxArguments() {
        final Syntax<String> syntax = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<String> optional = syntax.optional();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.then((OptionalSyntax<String>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.then((Syntax<String>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.then((OptionalSyntax<String>) null,
                                        (left, right) -> left))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.then((Syntax<String>) null, (left, right) -> left))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.then(optional, null))
                        .withMessage("combine"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.then(syntax, null))
                        .withMessage("combine"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.followedBy((OptionalSyntax<?>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> optional.followedBy((Syntax<?>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.map(null))
                        .withMessage("mapper"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.node(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.label(null))
                        .withMessage("label"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.between(null, syntax))
                        .withMessage("open"),
                () -> assertThatNullPointerException().isThrownBy(() -> optional.between(syntax, null))
                        .withMessage("close"));
    }

    @Test
    @DisplayName("consuming syntax methods reject null arguments with parameter names")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullSyntaxArguments() {
        final Syntax<String> syntax = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<String> optional = syntax.optional();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.then((OptionalSyntax<String>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.then((Syntax<String>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.then((OptionalSyntax<String>) null,
                                        (left, right) -> left))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.then((Syntax<String>) null, (left, right) -> left))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.then(optional, null))
                        .withMessage("combine"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.then(syntax, null))
                        .withMessage("combine"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.followedBy((OptionalSyntax<?>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.followedBy((Syntax<?>) null))
                        .withMessage("next"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.map(null))
                        .withMessage("mapper"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.node(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.label(null))
                        .withMessage("label"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.separatedBy(null))
                        .withMessage("separator"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> syntax.separatedByAllowTrailing(null))
                        .withMessage("separator"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.orElse(null))
                        .withMessage("fallback"));
    }

    @Test
    @DisplayName("token factories reject node, EOF and trivia kinds")
    void rejectsNonConsumableTokenKinds() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Combinators.token(kind(TK.ROOT)))
                        .withMessageContaining(kind(TK.ROOT).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Combinators.token(kind(TK.EOF)))
                        .withMessageContaining(kind(TK.EOF).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Combinators.text(kind(TK.WS)))
                        .withMessageContaining(kind(TK.WS).qualifiedName()));
    }

    @Test
    @DisplayName("contextual validates kinds, text and a remapped fixed spelling")
    void validatesContextualConstruction() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.ROOT), "get", kind(TK.GET)))
                        .withMessageContaining(kind(TK.ROOT).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.IDENT), "get", kind(TK.EOF)))
                        .withMessageContaining(kind(TK.EOF).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.IDENT), "", kind(TK.GET)))
                        .withMessage("contextual text must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.contextual(kind(TK.IDENT), "comma", kind(TK.COMMA)))
                        .withMessageContaining("differs from fixed text"));
    }

    @Test
    @DisplayName("custom requires a non-empty set of consumable token kinds")
    void validatesCustomFirstSet() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.custom(KindSet.empty(TestGrammar.vocabulary().registry()),
                                        parser -> null))
                        .withMessage("custom first set must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.custom(KindSet.of(kind(TK.EOF)), parser -> null))
                        .withMessageContaining(kind(TK.EOF).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.custom(KindSet.of(kind(TK.WS)), parser -> null))
                        .withMessageContaining(kind(TK.WS).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Combinators.custom(KindSet.of(kind(TK.ROOT)), parser -> null))
                        .withMessageContaining(kind(TK.ROOT).qualifiedName()));
    }

    @Test
    @DisplayName("labels, reference names and node wrappers validate their categories")
    void validatesNamesAndNodes() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Combinators.ref("  ")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Combinators.ref("a\nb")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> identifier.label("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> identifier.label("a\rb")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> identifier.node(kind(TK.IDENT)))
                        .withMessage("node(...) needs a node kind: " + kind(TK.IDENT).qualifiedName()));
    }

    @Test
    @DisplayName("choice construction copies its caller-owned varargs array")
    @SuppressWarnings({"unchecked", "varargs"})
    void copiesChoiceArray() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String> number = Combinators.text(kind(TK.NUMBER));
        final Syntax<String>[] rest = new Syntax[]{number};
        final Syntax<String> choice = Combinators.anyOf(identifier, rest);

        rest[0] = identifier;

        assertThat(Grammar.of(TestGrammar.vocabulary(), choice).parse(TestGrammar.tokens("1")).value())
                .isEqualTo("1");
    }

    @Test
    @DisplayName("one-level summaries are literal, bounded and non-recursive")
    void rendersBoundedSummaries() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String> labelled = identifier.label("a".repeat(31) + "😀z");
        final SyntaxRef<String> reference = Combinators.ref("type");

        assertAll(
                () -> assertThat(Combinators.token(kind(TK.IDENT)).toString())
                        .isEqualTo("Syntax[token IDENT]"),
                () -> assertThat(Combinators.anyOf(identifier, identifier).toString())
                        .isEqualTo("Syntax[anyOf 2]"),
                () -> assertThat(reference.toString()).isEqualTo("SyntaxRef[type, unset]"),
                () -> assertThat(labelled.toString())
                        .isEqualTo("Syntax[label \"" + "a".repeat(31) + "...\"]"),
                () -> assertThat(identifier.between(
                                Combinators.token(kind(TK.LP)), Combinators.token(kind(TK.RP))))
                        .hasToString("Syntax[between]"),
                () -> assertThat(identifier.separatedByAllowTrailing(Combinators.token(kind(TK.COMMA))))
                        .hasToString("OptionalSyntax[separatedByAllowTrailing]"));
    }

    @Test
    @DisplayName("construction, analysis, description and summaries never invoke user functions")
    void defersUserFunctionsUntilParsing() {
        final AtomicInteger calls = new AtomicInteger();
        final Syntax<String> custom = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            calls.incrementAndGet();
            parser.bump();
            return "custom";
        });
        final Syntax<String> root = custom.map(value -> {
            calls.incrementAndGet();
            return value;
        }).then(Combinators.succeed("suffix"), (left, right) -> {
            calls.incrementAndGet();
            return left + right;
        });

        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), root);
        final String description = grammar.describe();
        final String grammarSummary = grammar.toString();
        final String syntaxSummary = root.toString();

        assertAll(
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(description).isNotEmpty(),
                () -> assertThat(grammarSummary).isNotEmpty(),
                () -> assertThat(syntaxSummary).isNotEmpty());
    }
}
