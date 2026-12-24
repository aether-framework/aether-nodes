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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests ordered incremental document synchronization and diagnostic coalescing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocumentStoreTest {

    @Test
    @DisplayName("mixed incremental and whole-document changes use intermediate texts")
    void appliesMixedChangesInOrder() {
        final List<LspCodes> codes = new ArrayList<>();
        final DocumentStore store = new DocumentStore((code, args) -> codes.add(code));
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "abc")));

        final DocumentStore.ChangeResult change = store.changeResult(new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier(uri, 2),
                List.of(
                        new LspContentChange(range(0, 1, 0, 2), "X"),
                        new LspContentChange(null, "hello"),
                        new LspContentChange(range(0, 5, 0, 5), "!"))));

        assertThat(change).isNotNull();
        assertThat(change.replacements()).containsExactly(
                new TextReplacement(TextRange.of(1, 2), "X"),
                new TextReplacement(TextRange.of(0, 3), "hello"),
                new TextReplacement(TextRange.of(5, 5), "!"));
        assertThat(store.find(path).text().asString()).isEqualTo("hello!");
        assertThat(codes).isEmpty();
    }

    @Test
    @DisplayName("reversed and multiple past-end ranges report one clamp diagnostic")
    void reportsClampOnce() {
        final List<LspCodes> codes = new ArrayList<>();
        final DocumentStore store = new DocumentStore((code, args) -> codes.add(code));
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 5, "abcdef")));

        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(uri, 5), List.of(
                new LspContentChange(range(0, 3, 0, 1), "Z"),
                new LspContentChange(range(9, 0, 10, 0), "!"))));

        assertThat(store.find(path).text().asString()).isEqualTo("abcZdef!");
        assertThat(codes).containsExactly(LspCodes.RANGE_CLAMPED, LspCodes.VERSION_NOT_NEWER);
    }

    @Test
    @DisplayName("close removes the overlay and invalidates disk content")
    void closesAndInvalidatesDisk() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "a")));

        final WorkspaceChange change = store.close(
                new LspDidCloseParams(new LspTextDocumentIdentifier(uri)));

        assertThat(change).hasToString("WorkspaceChange[operations=2]");
        assertThat(store.find(path)).isNull();
        assertThat(store.uriOf(path)).isEqualTo(uri);
    }

    @Test
    @DisplayName("CR and LF edits in one notification use each intermediate line map")
    void appliesCrLfChangesWithinOneNotification() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        final String uri = "file:///ws/crlf.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "ab")));

        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(uri, 2), List.of(
                new LspContentChange(range(0, 1, 0, 1), "\r"),
                new LspContentChange(range(1, 0, 1, 0), "\n"))));

        assertThat(store.find(path).text().asString()).isEqualTo("a\r\nb");
    }

    @Test
    @DisplayName("equal versions are applied and report the exact old and new values")
    void appliesAndReportsNonIncreasingVersion() {
        final RecordingReporter reporter = new RecordingReporter();
        final DocumentStore store = new DocumentStore(reporter);
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 5, "old")));

        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(uri, 5),
                List.of(new LspContentChange(null, "new"))));

        assertThat(store.find(path).text().asString()).isEqualTo("new");
        assertThat(reporter.codes).containsExactly(LspCodes.VERSION_NOT_NEWER);
        assertThat(reporter.messages).containsExactly(
                "version 5 of file:///ws/a.tiny is not newer than 5");
    }

    @Test
    @DisplayName("change and close of an unopened document report AN0971 and do nothing")
    void ignoresUnknownDocument() {
        final RecordingReporter reporter = new RecordingReporter();
        final DocumentStore store = new DocumentStore(reporter);
        final String uri = "file:///ws/unknown.tiny";

        final WorkspaceChange change = store.change(new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier(uri, 2),
                List.of(new LspContentChange(null, "new"))));
        final WorkspaceChange close = store.close(
                new LspDidCloseParams(new LspTextDocumentIdentifier(uri)));

        assertThat(change).isNull();
        assertThat(close).isNull();
        assertThat(store.openCount()).isZero();
        assertThat(reporter.codes).containsExactly(
                LspCodes.DOCUMENT_NOT_OPEN, LspCodes.DOCUMENT_NOT_OPEN);
    }

    @Test
    @DisplayName("opening one canonical path twice replaces text without a diagnostic")
    void replacesDuplicateOpen() {
        final RecordingReporter reporter = new RecordingReporter();
        final DocumentStore store = new DocumentStore(reporter);
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);

        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "first")));
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 2, "second")));

        assertThat(store.openCount()).isOne();
        assertThat(store.find(path).text().asString()).isEqualTo("second");
        assertThat(reporter.codes).isEmpty();
    }

    @Test
    @DisplayName("equivalent URI spellings share a document while retaining the didOpen spelling")
    void sharesCanonicalDocumentIdentity() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        final String opened = "file:///c%3A/w/a.tiny";
        final String changed = "file:///c:/w/a.tiny";
        final VfsPath path = DocumentUris.toPath(opened);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(opened, "tiny", 1, "a")));

        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(changed, 2),
                List.of(new LspContentChange(null, "b"))));

        assertThat(store.find(path).text().asString()).isEqualTo("b");
        assertThat(store.find(path).uri()).isEqualTo(opened);
        assertThat(store.uriOf(path)).isEqualTo(opened);
    }

    @Test
    @DisplayName("states and versions are immutable snapshots of the open documents")
    void snapshotsVersions() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        final Map<VfsPath, DocumentStore.OpenDocument> none = store.openDocuments();
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 3, "a")));
        final Map<VfsPath, DocumentStore.OpenDocument> opened = store.openDocuments();
        final DocumentStore.OpenDocument first = store.find(path);
        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(uri, 4), List.of()));
        final Map<VfsPath, DocumentStore.OpenDocument> changed = store.openDocuments();
        final DocumentStore.OpenDocument second = store.find(path);
        store.close(new LspDidCloseParams(new LspTextDocumentIdentifier(uri)));

        assertThat(none).isEmpty();
        assertThat(opened).containsOnlyKeys(path);
        assertThat(opened.get(path)).isSameAs(first);
        assertThat(first.version()).isEqualTo(3);
        assertThat(changed).containsOnlyKeys(path);
        assertThat(changed.get(path)).isSameAs(second).isNotSameAs(first);
        assertThat(second.version()).isEqualTo(4);
        assertThat(store.openDocuments()).isEmpty();
    }

    @Test
    @DisplayName("open paths are an immutable snapshot sorted by canonical spelling")
    void snapshotsOpenPaths() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        store.open(new LspDidOpenParams(
                new LspTextDocumentItem("file:///ws/c.tiny", "tiny", 1, "c")));
        store.open(new LspDidOpenParams(
                new LspTextDocumentItem("file:///ws/a.tiny", "tiny", 1, "a")));
        store.open(new LspDidOpenParams(
                new LspTextDocumentItem("file:///ws/b.tiny", "tiny", 1, "b")));

        final List<VfsPath> snapshot = store.openPaths();
        store.close(new LspDidCloseParams(new LspTextDocumentIdentifier("file:///ws/a.tiny")));

        assertThat(snapshot).extracting(VfsPath::value).containsExactly(
                "file:///ws/a.tiny", "file:///ws/b.tiny", "file:///ws/c.tiny");
        assertThat(store.openPaths()).extracting(VfsPath::value)
                .containsExactly("file:///ws/b.tiny", "file:///ws/c.tiny");
        org.assertj.core.api.Assertions.assertThatThrownBy(snapshot::clear)
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("invalid syntax and decoded line breaks report AN0976 and are ignored")
    void ignoresInvalidUris() {
        final RecordingReporter reporter = new RecordingReporter();
        final DocumentStore store = new DocumentStore(reporter);

        assertThat(store.open(new LspDidOpenParams(
                new LspTextDocumentItem("file:///a b", "tiny", 1, "a")))).isNull();
        assertThat(store.open(new LspDidOpenParams(
                new LspTextDocumentItem("file:///a%0Ab", "tiny", 1, "a")))).isNull();

        assertThat(store.openCount()).isZero();
        assertThat(reporter.codes).containsExactly(LspCodes.INVALID_URI, LspCodes.INVALID_URI);
        assertThat(reporter.messages).containsExactly(
                "file:///a b is not a valid document URI",
                "file:///a%0Ab is not a valid document URI");
    }

    @Test
    @DisplayName("empty content changes update version without producing a workspace change")
    void acceptsEmptyContentChanges() {
        final RecordingReporter reporter = new RecordingReporter();
        final DocumentStore store = new DocumentStore(reporter);
        final String uri = "file:///ws/a.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "a")));

        final WorkspaceChange change = store.change(new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier(uri, 2), List.of()));

        assertThat(change).isNull();
        assertThat(store.find(path).version()).isEqualTo(2);
        assertThat(store.find(path).text().asString()).isEqualTo("a");
        assertThat(reporter.codes).isEmpty();
    }

    @Test
    @DisplayName("BOM character at the start counts as one ordinary UTF-16 unit")
    void editsAfterBomCharacter() {
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        final String uri = "file:///ws/bom.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, "\uFEFFx")));

        store.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(uri, 2),
                List.of(new LspContentChange(range(0, 1, 0, 1), "!"))));

        assertThat(store.find(path).text().asString()).isEqualTo("\uFEFF!x");
    }

    /**
     * Records synchronization codes and rendered messages.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingReporter implements DocumentStore.Reporter {

        /**
         * Codes in report order.
         */
        @NotNull
        private final List<LspCodes> codes = new ArrayList<>();

        /**
         * Plain messages in report order.
         */
        @NotNull
        private final List<String> messages = new ArrayList<>();

        /**
         * Creates an empty recorder.
         */
        private RecordingReporter() {
        }

        /**
         * Records one rendered synchronization report.
         *
         * @param code diagnostic code
         * @param args exact message arguments
         */
        @Override
        public void report(@NotNull final LspCodes code,
                           @NotNull final de.splatgames.aether.nodes.diagnostic.message.Arg @NotNull ... args) {
            this.codes.add(code);
            this.messages.add(code.template().bind(args).toPlainString());
        }
    }

    /**
     * Creates a protocol range.
     *
     * @param startLine start line
     * @param startCharacter start character
     * @param endLine end line
     * @param endCharacter end character
     * @return range value
     */
    @NotNull
    private static LspRange range(final int startLine, final int startCharacter,
                                  final int endLine, final int endCharacter) {
        return new LspRange(new LspPosition(startLine, startCharacter),
                new LspPosition(endLine, endCharacter));
    }
}
