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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEdit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies typed configuration views, source-order queries and value-token edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfToolingTest {

    /**
     * Shared complete configuration with one duplicate key.
     */
    @NotNull
    private static final String SAMPLE = "# c\n[server]\nhost = a   \nport = 80\nhost = b\n[other]\nhost = c\n";

    @Test
    @DisplayName("typed views list file items and optional tokens in source order")
    void viewsListItemsInOrder() {
        final ConfViews.ConfFile file = ConfViews.ConfFile.TYPE.require(parse(SAMPLE).root());
        final ConfViews.Header header = (ConfViews.Header) file.items().getFirst();
        final ConfViews.Entry entry = (ConfViews.Entry) file.items().get(1);
        final ConfViews.ConfFile malformed = ConfViews.ConfFile.TYPE.require(parse("[server]\nk\nk =\n").root());
        final ConfViews.Entry missingAssign = (ConfViews.Entry) malformed.items().get(1);
        final ConfViews.Entry emptyValue = (ConfViews.Entry) malformed.items().get(2);

        assertAll(
                () -> assertEquals(
                        List.of("Header", "Entry", "Entry", "Entry", "Header", "Entry"),
                        file.items().stream().map(item -> item.getClass().getSimpleName()).toList()),
                () -> assertEquals("server", Objects.requireNonNull(header.name()).text()),
                () -> assertEquals("host", Objects.requireNonNull(entry.key()).text()),
                () -> assertEquals("=", Objects.requireNonNull(entry.assign()).text()),
                () -> assertEquals("a", Objects.requireNonNull(entry.value()).text()),
                () -> assertNull(missingAssign.assign()),
                () -> assertNull(missingAssign.value()),
                () -> assertNotNull(emptyValue.assign()),
                () -> assertNull(emptyValue.value()));
    }

    @Test
    @DisplayName("views reject syntax nodes of another kind")
    void viewsRejectOtherKinds() {
        final SyntaxTree tree = parse("[a]\n");

        assertThrows(IllegalArgumentException.class, () -> new ConfViews.Entry(tree.root()));
    }

    @Test
    @DisplayName("directive views distinguish physical line starts from mid-line tokens")
    void directiveKnowsItsLineStart() {
        final ConfViews.Directive first = directive("@x\n", 0);
        final ConfViews.Directive afterComment = directive("# c\n@x\n", 0);
        final ConfViews.Directive indented = directive("  @x\n", 0);
        final ConfViews.Directive midLine = directive("[server] @x\n", 1);

        assertAll(
                () -> assertTrue(first.startsLine()),
                () -> assertTrue(afterComment.startsLine()),
                () -> assertTrue(indented.startsLine()),
                () -> assertFalse(midLine.startsLine()));
    }

    @Test
    @DisplayName("duplicate-key lookup is scoped by section and returns later occurrences")
    void findsDuplicateKeys() {
        final List<ConfViews.Entry> duplicates = ConfTooling.duplicateKeys(parse(SAMPLE));

        assertAll(
                () -> assertEquals(1, duplicates.size()),
                () -> assertEquals(35, Objects.requireNonNull(duplicates.getFirst().key()).span().start()),
                () -> assertEquals(39, Objects.requireNonNull(duplicates.getFirst().key()).span().end()));
    }

    @Test
    @DisplayName("entry lookup returns the last winning entry")
    void findsTheLastEntry() {
        final SyntaxTree tree = parse(SAMPLE);
        final ConfViews.Entry server = ConfTooling.findEntry(tree, "server", "host");
        final ConfViews.Entry other = ConfTooling.findEntry(tree, "other", "host");

        assertAll(
                () -> assertEquals("b", Objects.requireNonNull(Objects.requireNonNull(server).value()).text()),
                () -> assertEquals("c", Objects.requireNonNull(Objects.requireNonNull(other).value()).text()),
                () -> assertNull(ConfTooling.findEntry(tree, "missing", "host")));
    }

    @Test
    @DisplayName("entry lookup skips entries rejected by the checking route")
    void findsTheLastCheckedEntry() {
        final SyntaxTree tree = parse("[server]\nhost = a\nhost\n");
        final ConfViews.Entry entry = ConfTooling.findEntry(tree, "server", "host");

        assertEquals("a", Objects.requireNonNull(Objects.requireNonNull(entry).value()).text());
    }

    @Test
    @DisplayName("value replacement keeps attached trivia and yields a reparsable edit")
    void replacesAValueKeepingTrivia() {
        final SyntaxTree tree = parse(SAMPLE);
        final ConfViews.Entry entry = Objects.requireNonNull(ConfTooling.findEntry(tree, "server", "host"));
        final SyntaxEdit edit = ConfTooling.setValue(tree, entry, "example.org");
        final TextEdit textEdit = edit.textEdits().getFirst();
        final LanguageResult<SyntaxTree> reparsed = ConfLanguage.LANGUAGE.parse("app.conf", edit.newTree().text());

        assertAll(
                () -> assertEquals(
                        "# c\n[server]\nhost = a   \nport = 80\nhost = example.org\n[other]\nhost = c\n",
                        edit.newTree().text()),
                () -> assertEquals(42, textEdit.span().start()),
                () -> assertEquals(44, textEdit.span().end()),
                () -> assertEquals("example.org\n", textEdit.replacement()),
                () -> assertTrue(reparsed.diagnostics().isEmpty()),
                () -> assertEquals(
                        SyntaxDump.indented(edit.newTree().root()),
                        SyntaxDump.indented(Objects.requireNonNull(reparsed.value()).root())));
    }

    @Test
    @DisplayName("value replacement rejects missing values, surrounding blanks and line terminators")
    void rejectsUnusableValues() {
        final SyntaxTree tree = parse("[server]\nhost = a\nempty =\n");
        final ConfViews.Entry host = Objects.requireNonNull(ConfTooling.findEntry(tree, "server", "host"));
        final ConfViews.Entry empty = Objects.requireNonNull(ConfTooling.findEntry(tree, "server", "empty"));
        final String[] unusable = {"", " x", "x ", "\tx", "a\nb", "a\rb"};

        assertEquals("entry has no value to replace", assertThrows(
                IllegalArgumentException.class,
                () -> ConfTooling.setValue(tree, empty, "x")).getMessage());
        for (final String value : unusable) {
            assertEquals("value must be one non-empty line without surrounding blanks", assertThrows(
                    IllegalArgumentException.class,
                    () -> ConfTooling.setValue(tree, host, value)).getMessage());
        }
        final SyntaxTree other = parse("[server]\nhost = b\n");
        final ConfViews.Entry foreign = Objects.requireNonNull(ConfTooling.findEntry(other, "server", "host"));
        assertThrows(IllegalArgumentException.class, () -> ConfTooling.setValue(tree, foreign, "x"));
    }

    @Test
    @DisplayName("tooling entry points reject null arguments")
    void rejectsNulls() {
        final SyntaxTree tree = parse(SAMPLE);
        final ConfViews.Entry entry = Objects.requireNonNull(ConfTooling.findEntry(tree, "server", "host"));

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.duplicateKeys(null)),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.findEntry(null, "server", "host")),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.findEntry(tree, null, "host")),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.findEntry(tree, "server", null)),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.setValue(null, entry, "x")),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.setValue(tree, null, "x")),
                () -> assertThrows(NullPointerException.class, () -> ConfTooling.setValue(tree, entry, null)));
    }

    /**
     * Parses one physical source and requires its tree.
     *
     * @param text complete source text
     * @return attached lossless tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final String text) {
        return Objects.requireNonNull(ConfLanguage.LANGUAGE.parse("app.conf", text).value());
    }

    /**
     * Returns a directive item at one typed-item index.
     *
     * @param text physical source containing the directive
     * @param index typed item index
     * @return directive view
     */
    @NotNull
    private static ConfViews.Directive directive(@NotNull final String text, final int index) {
        return (ConfViews.Directive) ConfViews.ConfFile.TYPE.require(parse(text).root()).items().get(index);
    }
}
