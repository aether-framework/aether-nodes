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

package de.splatgames.aether.nodes.benchmarks.inputs;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared configuration fixture's lossless lexical, parse and tree shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigSyntaxTest {

    @Test
    @DisplayName("the configuration fixture builds a lossless attached tree")
    void buildsLosslessTree() {
        final String text = BenchmarkInputs.config(4096);
        final SyntaxTree tree = ConfigSyntax.tree(text);

        assertAll(
                () -> assertThat(text).hasSize(4099),
                () -> assertThat(tree.text()).isEqualTo(text),
                () -> assertThat(tree.unit()).isNotNull());
    }

    @Test
    @DisplayName("the configuration fixture retains its pinned token, event and root shape")
    void retainsPinnedShape() {
        final String text = BenchmarkInputs.config(4096);
        final TokenBuffer tokens = ConfigSyntax.tokenize(text);
        final ParseEvents events = ConfigSyntax.parse(tokens);
        final SyntaxTree tree = events.replay(GreenTreeSink.builder(tokens).build());

        assertAll(
                () -> assertThat(tokens.size()).isEqualTo(1054),
                () -> assertThat(events.size()).isEqualTo(1144),
                () -> assertThat(events.errors()).isEmpty(),
                () -> assertThat(tree.root().kind()).isEqualTo(ConfigSyntax.kind(ConfigKind.FILE)),
                () -> assertThat(tree.root().elementCount()).isEqualTo(81),
                () -> assertThat(tree.root().containsError()).isFalse());
    }

    @Test
    @DisplayName("the configuration fixture retains its pinned dump prefix")
    void retainsPinnedDumpPrefix() {
        final String dump = SyntaxDump.indented(ConfigSyntax.tree(BenchmarkInputs.config(4096)).root());

        assertThat(dump).startsWith("""
                FILE@0..4099
                  SECTION@0..14
                    HEADER@0..14
                      L_BRACKET@0..1 "["
                      IDENT@1..12 "unadnx0ga7n"
                      R_BRACKET@12..13 "]"
                      NEWLINE@13..14 "\\n"
                """);
    }

    @Test
    @DisplayName("entry cursors are returned in ascending document order")
    void returnsEntriesInDocumentOrder() {
        final List<SyntaxNode> entries = ConfigSyntax.entries(ConfigSyntax.tree(BenchmarkInputs.config(4096)));

        assertThat(entries).hasSize(83).allSatisfy(entry ->
                assertThat(entry.kind()).isEqualTo(ConfigSyntax.kind(ConfigKind.ENTRY)));
        for (int index = 1; index < entries.size(); index++) {
            assertThat(entries.get(index).fullRange().start())
                    .isGreaterThan(entries.get(index - 1).fullRange().start());
        }
    }

    @Test
    @DisplayName("astral and combining text remains lossless and error free")
    void acceptsUnicodeText() {
        final String text = BenchmarkInputs.astral(4096);
        final SyntaxTree tree = ConfigSyntax.tree(text);

        assertAll(
                () -> assertThat(text).hasSize(4098),
                () -> assertThat(tree.text()).isEqualTo(text),
                () -> assertThat(tree.root().containsError()).isFalse());
    }

    @Test
    @DisplayName("CRLF configuration text remains lossless and error free")
    void acceptsCrlfText() {
        final String text = BenchmarkInputs.crlf(BenchmarkInputs.config(256));
        final SyntaxTree tree = ConfigSyntax.tree(text);

        assertAll(
                () -> assertThat(tree.text()).isEqualTo(text),
                () -> assertThat(tree.root().containsError()).isFalse());
    }

    @Test
    @DisplayName("comments stop before CR and LF line terminators")
    void tokenizesCommentLineTerminators() {
        final TokenBuffer crlf = ConfigSyntax.tokenize("#c\r\nk = 1\r\n");
        final TokenBuffer cr = ConfigSyntax.tokenize("#c\rk = 1\n");

        assertAll(
                () -> assertThat(crlf.size()).isEqualTo(9),
                () -> assertThat(crlf.kind(0)).isEqualTo(ConfigSyntax.kind(ConfigKind.COMMENT)),
                () -> assertThat(crlf.text(0)).isEqualTo("#c"),
                () -> assertThat(crlf.kind(1)).isEqualTo(ConfigSyntax.kind(ConfigKind.NEWLINE)),
                () -> assertThat(crlf.text(1)).isEqualTo("\r\n"),
                () -> assertThat(cr.size()).isEqualTo(9),
                () -> assertThat(cr.kind(0)).isEqualTo(ConfigSyntax.kind(ConfigKind.COMMENT)),
                () -> assertThat(cr.text(0)).isEqualTo("#c"),
                () -> assertThat(cr.kind(1)).isEqualTo(ConfigSyntax.kind(ConfigKind.NEWLINE)),
                () -> assertThat(cr.text(1)).isEqualTo("\r"));
    }

    @Test
    @DisplayName("malformed text remains lossless and produces an error shape")
    void recoversMalformedText() {
        final String text = "= ] \"open\n[x";
        final SyntaxTree tree = ConfigSyntax.tree(text);

        assertAll(
                () -> assertThat(tree.text()).isEqualTo(text),
                () -> assertThat(tree.root().containsError()).isTrue());
    }

    @Test
    @DisplayName("empty source and the empty stand-in produce empty trees")
    void handlesEmptyText() {
        final SyntaxTree parsed = ConfigSyntax.tree("");
        final SyntaxTree standIn = ConfigSyntax.emptyTree();
        final List<SyntaxNode> firstEntries = ConfigSyntax.entries(standIn);
        final List<SyntaxNode> secondEntries = ConfigSyntax.entries(standIn);

        assertAll(
                () -> assertThat(parsed.text()).isEmpty(),
                () -> assertThat(standIn.text()).isEmpty(),
                () -> {
                    assertThat(firstEntries).isEmpty();
                    assertThat(firstEntries).isNotSameAs(secondEntries);
                },
                () -> assertThatThrownBy(firstEntries::clear).isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("repeated text reaches its target in complete deterministic blocks")
    void repeatsDeterministicCorpus() {
        final String block = BenchmarkInputs.config(1024);
        final String repeated = ConfigSyntax.repeated(4096);

        assertAll(
                () -> assertThat(ConfigSyntax.repeated(0)).isEmpty(),
                () -> assertThat(repeated).hasSize(4148).startsWith(block),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ConfigSyntax.repeated(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ConfigSyntax.repeated(Integer.MAX_VALUE))
                        .withMessageContaining("targetChars"));
    }

    @Test
    @DisplayName("fixture entry points reject null arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ConfigSyntax.kind(null))
                        .withMessageContaining("declaration"),
                () -> assertThatNullPointerException().isThrownBy(() -> ConfigSyntax.tokenize(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ConfigSyntax.parse(null))
                        .withMessageContaining("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> ConfigSyntax.tree(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ConfigSyntax.entries(null))
                        .withMessageContaining("tree"));
    }
}
