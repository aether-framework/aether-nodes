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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies interned syntax-kind identity, metadata, display derivation and flags.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxKindTest {

    @Test
    @DisplayName("enum kinds receive ordinal ids and stable names")
    void exposesDenseIdsAndNames() {
        final List<SyntaxKind> kinds = CalcKind.KINDS.kinds();

        assertThat(kinds).hasSize(26);
        for (int index = 0; index < kinds.size(); index++) {
            final int expectedId = index;
            final SyntaxKind kind = kinds.get(index);
            assertAll(
                    () -> assertThat(kind.id()).isEqualTo(expectedId),
                    () -> assertThat(kind.hashCode()).isEqualTo(kind.id()),
                    () -> assertThat(kind.namespace()).isEqualTo("calckind"),
                    () -> assertThat(kind.registry()).isSameAs(CalcKind.KINDS.registry()));
        }
        final SyntaxKind plus = CalcKind.KINDS.kind(CalcKind.PLUS);
        assertAll(
                () -> assertThat(plus.name()).isEqualTo("PLUS"),
                () -> assertThat(plus.qualifiedName()).isEqualTo("calckind:PLUS"),
                () -> assertThat(plus).hasToString("PLUS"));
    }

    @Test
    @DisplayName("display text follows explicit, fixed, eof and declared-name rules")
    void derivesDisplayText() {
        assertAll(
                () -> assertThat(kind(CalcKind.NUMBER).display()).isEqualTo("number"),
                () -> assertThat(kind(CalcKind.IDENT).display()).isEqualTo("ident"),
                () -> assertThat(kind(CalcKind.LET).display()).isEqualTo("`let`"),
                () -> assertThat(kind(CalcKind.VERSION).display()).isEqualTo("`version`"),
                () -> assertThat(kind(CalcKind.LT_LT_EQ).display()).isEqualTo("`<<=`"),
                () -> assertThat(kind(CalcKind.WHITESPACE).display()).isEqualTo("whitespace"),
                () -> assertThat(kind(CalcKind.LINE_COMMENT).display()).isEqualTo("line comment"),
                () -> assertThat(kind(CalcKind.DOC_COMMENT).display()).isEqualTo("doc comment"),
                () -> assertThat(kind(CalcKind.INDENT).display()).isEqualTo("indent"),
                () -> assertThat(kind(CalcKind.UNKNOWN).display()).isEqualTo("unknown"),
                () -> assertThat(kind(CalcKind.EOF).display()).isEqualTo("end of input"),
                () -> assertThat(kind(CalcKind.BINARY).display()).isEqualTo("binary"),
                () -> assertThat(kind(CalcKind.ERROR).display()).isEqualTo("error"));

        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind eof = registry.register("x", "EOF", KindSpec.eof().withDisplay("end of file"));
        assertThat(eof.display()).isEqualTo("end of file");
    }

    @Test
    @DisplayName("derived display text uses the root locale")
    void derivesDisplayTextIndependentlyOfDefaultLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            final KindRegistry registry = KindRegistry.create();
            final SyntaxKind ident = registry.register("locale", "IDENT", KindSpec.token());
            final SyntaxKind lineComment = registry.register("locale", "LINE_COMMENT", KindSpec.comment());

            assertAll(
                    () -> assertThat(ident.display()).isEqualTo("ident"),
                    () -> assertThat(lineComment.display()).isEqualTo("line comment"));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("flag accessors reproduce every fixture category")
    void exposesCategoryFlags() {
        assertAll(
                () -> assertFlags(kind(CalcKind.NUMBER), true, false, false, false, false,
                        false, false, false, false, false),
                () -> assertFlags(kind(CalcKind.LET), true, false, false, false, false,
                        false, false, false, true, false),
                () -> assertFlags(kind(CalcKind.VERSION), true, false, false, false, false,
                        false, false, false, false, true),
                () -> assertFlags(kind(CalcKind.WHITESPACE), true, false, true, false, false,
                        false, false, false, false, false),
                () -> assertFlags(kind(CalcKind.LINE_COMMENT), true, false, true, true, false,
                        false, false, false, false, false),
                () -> assertFlags(kind(CalcKind.DOC_COMMENT), true, false, true, true, true,
                        false, false, false, false, false),
                () -> assertFlags(kind(CalcKind.INDENT), true, false, false, false, false,
                        false, false, true, false, false),
                () -> assertFlags(kind(CalcKind.UNKNOWN), true, false, false, false, false,
                        true, false, false, false, false),
                () -> assertFlags(kind(CalcKind.EOF), true, false, false, false, false,
                        false, true, false, false, false),
                () -> assertFlags(kind(CalcKind.BINARY), false, true, false, false, false,
                        false, false, false, false, false),
                () -> assertFlags(kind(CalcKind.ERROR), false, true, false, false, false,
                        true, false, false, false, false));
    }

    @Test
    @DisplayName("declaration is the enum constant and direct kinds have no declaration")
    void exposesOptionalDeclaration() {
        final SyntaxKind enumKind = kind(CalcKind.ERROR);
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind direct = registry.register("x", "TOKEN", KindSpec.token());

        assertAll(
                () -> assertThat(enumKind.declaration()).isSameAs(CalcKind.ERROR),
                () -> assertThat(direct.declaration()).isNull());
    }

    @Test
    @DisplayName("equality is identity even when isolated registries assign the same id")
    void usesIdentityEquality() {
        final KindRegistry firstRegistry = KindRegistry.create();
        final KindRegistry secondRegistry = KindRegistry.create();
        final SyntaxKind first = firstRegistry.register("x", "TOKEN", KindSpec.token());
        final SyntaxKind same = firstRegistry.kind(0);
        final SyntaxKind isolated = secondRegistry.register("x", "TOKEN", KindSpec.token());

        assertAll(
                () -> assertThat(first).isSameAs(same),
                () -> assertThat(first.equals(same)).isTrue(),
                () -> assertThat(first).isNotSameAs(isolated),
                () -> assertThat(first.equals(isolated)).isFalse(),
                () -> assertThat(first.hashCode()).isEqualTo(isolated.hashCode()));
    }

    /**
     * Returns one mapped fixture kind.
     *
     * @param constant the fixture declaration constant
     * @return the corresponding syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final CalcKind constant) {
        return CalcKind.KINDS.kind(constant);
    }

    /**
     * Compares one kind's ten public category flags with literal expectations.
     *
     * @param kind the kind to inspect
     * @param token expected token flag
     * @param node expected node flag
     * @param trivia expected trivia flag
     * @param comment expected comment flag
     * @param docComment expected documentation-comment flag
     * @param error expected error flag
     * @param eof expected end-of-input flag
     * @param virtual expected virtual-token flag
     * @param keyword expected keyword flag
     * @param contextual expected contextual-keyword flag
     */
    private static void assertFlags(@NotNull final SyntaxKind kind, final boolean token, final boolean node,
                                    final boolean trivia, final boolean comment, final boolean docComment,
                                    final boolean error, final boolean eof, final boolean virtual,
                                    final boolean keyword, final boolean contextual) {
        assertThat(new boolean[]{
                kind.isToken(),
                kind.isNode(),
                kind.isTrivia(),
                kind.isComment(),
                kind.isDocComment(),
                kind.isError(),
                kind.isEof(),
                kind.isVirtual(),
                kind.isKeyword(),
                kind.isContextual()
        }).containsExactly(token, node, trivia, comment, docComment, error, eof, virtual, keyword, contextual);
    }
}
