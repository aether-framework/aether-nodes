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

import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the conversion of workspace edits and the versions they carry.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class WorkspaceEditConversionsTest {

    /**
     * Fixture document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    @Test
    @DisplayName("a request keeps the version of its text through change, close and reopening with a lower version")
    void keepsVersionOfRequest() {
        try (Fixture fixture = new Fixture("abc")) {
            final RequestScope before = fixture.scope(true);
            fixture.documents.change(new LspDidChangeParams(new LspVersionedTextDocumentIdentifier(URI, 9),
                    List.of(new LspContentChange(null, "xabc"))));
            final RequestScope changed = fixture.scope(true);
            fixture.documents.close(new LspDidCloseParams(new LspTextDocumentIdentifier(URI)));
            final RequestScope closed = fixture.scope(true);
            fixture.documents.open(new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 2, "abc")));

            assertThat(fixture.version(before)).isEqualTo(5);
            assertThat(fixture.version(before.withCancellation(before.cancellation()))).isEqualTo(5);
            assertThat(fixture.version(changed)).isEqualTo(9);
            assertThat(fixture.version(closed)).isNull();
            assertThat(fixture.version(fixture.scope(true))).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("without document changes the edit goes by the URI the client used")
    void fallsBackToChanges() {
        try (Fixture fixture = new Fixture("abc")) {
            final RequestScope scope = fixture.scope(false);
            final LspWorkspaceEdit edit = WorkspaceEditConversions.workspaceEdit(
                    fixture.edit(TextRange.of(1, 2)), scope, scope::positions);

            assertThat(edit.documentChanges()).isNull();
            assertThat(edit.changes()).containsOnlyKeys(URI);
            assertThat(edit.changes().get(URI)).singleElement().satisfies(single -> {
                assertThat(single.range().start().character()).isEqualTo(1);
                assertThat(single.range().end().character()).isEqualTo(2);
                assertThat(single.newText()).isEqualTo("Z");
            });
        }
    }

    @Test
    @DisplayName("an edit between CR and LF or inside a surrogate pair is refused, and an action with one is left out")
    void refusesInexactEdits() {
        try (Fixture fixture = new Fixture("a\r\nb\uD83D\uDE00c")) {
            assertThat(fixture.convert(TextRange.of(1, 2))).as("CR alone").isNull();
            assertThat(fixture.convert(TextRange.of(2, 3))).as("LF alone").isNull();
            assertThat(fixture.convert(TextRange.of(5, 6))).as("second half of the pair").isNull();
            assertThat(fixture.convert(TextRange.of(1, 3))).as("the whole line break").isNotNull();
            assertThat(fixture.convert(TextRange.of(4, 6))).as("the whole pair").isNotNull();
            assertThat(fixture.convert(TextRange.of(7, 7))).as("the end").isNotNull();

            final RequestScope scope = fixture.scope(true);
            final List<String> leftOut = new ArrayList<>();
            assertThat(CodeActionConversions.codeActions(List.of(
                            CodeAction.of("inexact", CodeActionKind.REFACTOR, fixture.edit(TextRange.of(1, 2))),
                            CodeAction.of("exact", CodeActionKind.REFACTOR, fixture.edit(TextRange.of(0, 1)))),
                    URI, "session", List.of(), scope, scope::positions, (action, reason) -> leftOut.add(reason)))
                    .extracting(LspCodeAction::title).containsExactly("exact");
            assertThat(leftOut).containsExactly("the edit of the `refactor` action has no exact positions");
        }
    }

    @ParameterizedTest(name = "{0} with the folders {1}: {2}")
    @CsvSource({
            "file:///ws/b.tiny, '', true",
            "file:///ws/b.tiny, file:///ws, true",
            "file:///ws/b.tiny, file:///ws/, true",
            "file:///ws/b.tiny, FILE://localhost/ws, true",
            "file:///ws/deep/b.tiny, file:///other file:///ws, true",
            "file:///my%20ws/b.tiny, file:///my%20ws, true",
            "file:///ws/b.tiny, file:///, true",
            "file:///ws/b.tiny, file:///other, false",
            "file:///ws2/b.tiny, file:///ws, false",
            "file:///ws, file:///ws, false",
            "file:///ws/../lib/b.tiny, file:///ws, false",
            "file:///lib/../ws/b.tiny, file:///ws, true",
            "file://server/ws/b.tiny, file:///ws, false",
            "file:///ws/b.tiny, vscode-vfs://github/ws, false",
            "file:///ws/b.tiny, file:relative, false",
            "virtual:std, '', false",
            "jar:file:/ws/lib.jar!/std.tiny, '', false",
            "jar:file:/ws/lib.jar!/std.tiny, jar:file:/ws/lib.jar!/, false",
            "mem:///ws/b.tiny, mem:///ws, false"})
    @DisplayName("a closed file takes edits only as a file inside of the workspace folders, if there are any")
    void limitsClosedFiles(@NotNull final String uri, @NotNull final String folders, final boolean allowed) {
        try (Fixture fixture = new Fixture("abc")) {
            fixture.host.apply(WorkspaceChange.builder().diskChanged(DocumentUris.toPath(uri)).build());
            final RequestScope scope = fixture.scope(true,
                    folders.isEmpty() ? List.of() : List.of(folders.split(" ", -1)));
            final FileId target = Objects.requireNonNull(scope.analysis().fileId(DocumentUris.toPath(uri)));

            assertThat(WorkspaceEditConversions.mayEdit(target, scope)).isEqualTo(allowed);
            assertThat(WorkspaceEditConversions.mayEdit(fixture.file, scope)).as("open").isTrue();
        }
    }

    @Test
    @DisplayName("an open document of unknown version takes edits as an open one, and its edit names no version")
    void editsDocumentOfUnknownVersion() {
        try (Fixture fixture = new Fixture("abc")) {
            final List<VfsPath> asked = new ArrayList<>();
            final RequestScope scope = fixture.diverged(asked);

            assertThat(WorkspaceEditConversions.isOpen(fixture.file, scope)).isTrue();
            assertThat(WorkspaceEditConversions.mayEdit(fixture.file, scope)).as("outside of the folders").isTrue();
            assertThat(fixture.version(scope)).isNull();
            assertThat(asked).containsOnly(DocumentUris.toPath(URI));
        }
    }

    /**
     * Owns a host with one document of version 5.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Fixture implements AutoCloseable {

        /**
         * Analysis host.
         */
        @NotNull
        private final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features()).build();

        /**
         * Open documents.
         */
        @NotNull
        private final DocumentStore documents = new DocumentStore((code, args) -> {
        });

        /**
         * The document.
         */
        @NotNull
        private final FileId file;

        /**
         * Opens the document.
         *
         * @param text its text
         */
        private Fixture(@NotNull final String text) {
            this.host.apply(Objects.requireNonNull(this.documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(URI, "tiny", 5, text)))));
            this.file = Objects.requireNonNull(this.host.snapshot().fileId(DocumentUris.toPath(URI)));
        }

        /**
         * Captures a request.
         *
         * @param versioned whether the client understands versioned edits
         * @return request scope
         */
        @NotNull
        private RequestScope scope(final boolean versioned) {
            return this.scope(versioned, List.of());
        }

        /**
         * Captures a request of a client with workspace folders.
         *
         * @param versioned whether the client understands versioned edits
         * @param folders URIs of the folders
         * @return request scope
         */
        @NotNull
        private RequestScope scope(final boolean versioned, @NotNull final List<String> folders) {
            return new RequestScope(this.host.snapshot(), ClientCapabilities.of(
                    versioned ? ClientCapabilityPresets.vscodeLike() : ClientCapabilityPresets.minimal()),
                    new ClientChannel(new LifecycleGate()), this.documents, folders);
        }

        /**
         * Captures a request of a client whose folder does not contain the document and whose version of it is
         * unknown.
         *
         * @param asked receives each document whose version is asked for
         * @return request scope
         */
        @NotNull
        private RequestScope diverged(@NotNull final List<VfsPath> asked) {
            final RecordingLoader loader = new RecordingLoader(FileLoader.none());
            return new RequestScope(this.host.snapshot(), ClientCapabilities.of(ClientCapabilityPresets.vscodeLike()),
                    new ClientChannel(new LifecycleGate()), this.documents, List.of("file:///other"),
                    new RequestScope.Divergence() {

                        /**
                         * Fails, because a conversion reports nothing.
                         *
                         * @param target path of the document
                         * @param document state of the document
                         */
                        @Override
                        public void versionDiverged(@NotNull final VfsPath target,
                                                    @NotNull final DocumentStore.OpenDocument document) {
                            throw new AssertionError("not expected");
                        }

                        /**
                         * Records the question.
                         *
                         * @param target path of the document
                         * @param document state of the document
                         * @return {@code true}
                         */
                        @Override
                        public boolean isDiverged(@NotNull final VfsPath target,
                                                  @NotNull final DocumentStore.OpenDocument document) {
                            asked.add(target);
                            return true;
                        }
                    }, new ClosedFileCheck(loader, this.host::revision, paths -> {
                    }));
        }

        /**
         * Converts an edit and reads its version.
         *
         * @param scope captured request
         * @return version in the converted edit
         */
        @Nullable
        private Integer version(@NotNull final RequestScope scope) {
            return Objects.requireNonNull(WorkspaceEditConversions.workspaceEdit(
                    this.edit(TextRange.of(0, 1)), scope, scope::positions))
                    .documentChanges().getFirst().textDocument().version();
        }

        /**
         * Creates an edit that puts one letter in place of a range.
         *
         * @param range replaced range
         * @return the edit
         */
        @NotNull
        private WorkspaceEdit edit(@NotNull final TextRange range) {
            return WorkspaceEdit.of(this.file, List.of(new TextReplacement(range, "Z")));
        }

        /**
         * Converts an edit that puts one letter in place of a range.
         *
         * @param range replaced range
         * @return converted edit, or {@code null} when it has no exact positions
         */
        @Nullable
        private LspWorkspaceEdit convert(@NotNull final TextRange range) {
            final RequestScope scope = this.scope(true);
            return WorkspaceEditConversions.workspaceEdit(this.edit(range), scope, scope::positions);
        }

        /**
         * Closes the host.
         */
        @Override
        public void close() {
            this.host.close();
        }
    }
}
