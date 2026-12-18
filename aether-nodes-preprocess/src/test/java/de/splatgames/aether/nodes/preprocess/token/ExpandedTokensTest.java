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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable expanded-token input contract and run metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpandedTokensTest {

    @Test
    @DisplayName("token input includes an exact root EOF and authoritative spellings")
    void exposesTokenInputContract() {
        final MiniCpp.Run run = MiniCpp.run("A+b", MiniCpp.table("A long"));
        final ExpandedTokens tokens = run.output();
        final int eof = tokens.size() - 1;

        assertAll(
                () -> assertThat(tokens.vocabulary()).isSameAs(MiniCpp.VOCABULARY),
                () -> assertThat(tokens.size()).isEqualTo(4),
                () -> assertThat(tokens.kind(0)).isSameAs(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)),
                () -> assertThat(tokens.kind(eof)).isSameAs(MiniCpp.VOCABULARY.eof()),
                () -> assertThat(tokens.kindId(eof)).isEqualTo(MiniCpp.VOCABULARY.eof().id()),
                () -> assertThat(tokens.text(0)).isEqualTo("long"),
                () -> assertThat(tokens.text(eof)).isEmpty(),
                () -> assertThat(tokens.textEquals(0, "long")).isTrue(),
                () -> assertThat(tokens.textEquals(0, "lon")).isFalse(),
                () -> assertThat(tokens.textEquals(0, "longer")).isFalse(),
                () -> assertThat(tokens.isContiguous()).isFalse(),
                () -> assertThat(tokens.location(eof))
                        .isEqualTo(run.root().span(run.root().length(), run.root().length())),
                () -> assertThat(tokens.sources()).isSameAs(run.root().map()));
    }

    @Test
    @DisplayName("location columns and derived adjacency agree")
    void exposesLocationsAndFlags() {
        final MiniCpp.Run run = MiniCpp.run("x+y z", MacroTable.empty());
        final ExpandedTokens tokens = run.output();

        assertAll(
                () -> assertThat(tokens.location(0))
                        .isEqualTo(Span.of(tokens.unitId(0), tokens.start(0), tokens.end(0))),
                () -> assertThat(tokens.location(1))
                        .isEqualTo(Span.of(tokens.unitId(1), tokens.start(1), tokens.end(1))),
                () -> assertThat(tokens.flags(0) & TokenFlags.JOINT_WITH_NEXT).isNotZero(),
                () -> assertThat(tokens.flags(1) & TokenFlags.JOINT_WITH_NEXT).isNotZero(),
                () -> assertThat(tokens.flags(2) & TokenFlags.JOINT_WITH_NEXT).isZero(),
                () -> assertThat(tokens.flags(3) & TokenFlags.JOINT_WITH_NEXT).isZero(),
                () -> assertThat(tokens.flags(0) & 0x80).isZero());
    }

    @Test
    @DisplayName("all indexed methods reject every invalid index")
    void rejectsInvalidIndices() {
        final ExpandedTokens tokens = MiniCpp.run("a", MacroTable.empty()).output();
        final int size = tokens.size();

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.kind(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.kindId(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.flags(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.unitId(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.start(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.end(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.text(size)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.textEquals(size, "")),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> tokens.location(size)),
                () -> assertThatNullPointerException().isThrownBy(() -> tokens.textEquals(0, null)));
    }

    @Test
    @DisplayName("report, macro identity, error proof, and summary describe the run")
    void exposesRunMetadata() {
        final MacroTable unchanged = MiniCpp.table("A 1");
        final MiniCpp.Run success = MiniCpp.run("A", unchanged);
        final MiniCpp.Run failure = MiniCpp.run("F(1,2)", MiniCpp.table("F(x) x"));

        assertAll(
                () -> assertThat(success.output().macros()).isSameAs(unchanged),
                () -> assertThat(success.output().report().steps()).isEqualTo(1),
                () -> assertThat(success.output().report().outputSize()).isEqualTo(1),
                () -> assertThat(success.output().errorProof()).isNull(),
                () -> assertThat(success.output().toString())
                        .isEqualTo("ExpandedTokens[1 tokens, FULL, budgetExhausted=false]"),
                () -> assertThat(failure.output().errorProof())
                        .isSameAs(failure.output().report().errorProof()),
                () -> assertThat(failure.output().errorProof()).isNotNull());
    }

    @Test
    @DisplayName("lexer diagnostics are an immutable output-owned snapshot")
    void exposesImmutableLexerDiagnostics() {
        final MiniCpp.Run run = MiniCpp.run("a \"oops\n", MacroTable.empty());
        final ExpandedTokens tokens = run.output();

        assertAll(
                () -> assertThat(tokens.diagnostics()).hasSize(1),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> tokens.diagnostics().add(tokens.diagnostics().getFirst())),
                () -> assertThat(tokens.diagnostics().stream().map(Diagnostic::code))
                        .allMatch(code -> code != null && code.id().equals("AN0101")));
    }
}
