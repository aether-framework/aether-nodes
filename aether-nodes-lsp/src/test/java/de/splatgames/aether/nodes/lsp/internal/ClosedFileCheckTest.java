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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the comparison of closed files with the disk.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ClosedFileCheckTest {

    /**
     * First closed file.
     */
    @NotNull
    private static final VfsPath FIRST = VfsPath.of("file:///ws/first.tiny");

    /**
     * Second closed file.
     */
    @NotNull
    private static final VfsPath SECOND = VfsPath.of("file:///ws/second.tiny");

    @Test
    @DisplayName("equal characters pass, whatever the byte order mark, and each file is loaded once")
    void acceptsEqualText() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            fixture.disk.put(FIRST, () -> new LoadedFile(SourceText.of("other name", "abc", 3), List.of()));
            fixture.loaded.clear();

            assertThat(fixture.changed(FIRST, SECOND, FIRST)).isEmpty();
            assertThat(fixture.loaded).containsExactly(FIRST, SECOND);
            assertThat(fixture.reported).isEmpty();
            assertThat(fixture.changed()).isEmpty();
        }
    }

    @Test
    @DisplayName("changed, vanished and unreadable files are reported together, in order")
    void reportsChangedFiles() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            fixture.put(FIRST, "abd");
            fixture.disk.put(SECOND, () -> null);
            assertThat(fixture.changed(SECOND, FIRST)).containsExactly(fixture.file(SECOND), fixture.file(FIRST));

            fixture.put(FIRST, "abc");
            fixture.disk.put(SECOND, () -> {
                throw new SecurityException("denied");
            });
            assertThat(fixture.changed(FIRST, SECOND)).containsExactly(fixture.file(SECOND));

            fixture.disk.put(SECOND, () -> {
                throw CancelledException.shared();
            });
            assertThat(fixture.changed(SECOND)).as("a loader that gives up on its own").hasSize(1);
            assertThat(fixture.reported).containsExactly(List.of(SECOND, FIRST), List.of(SECOND), List.of(SECOND));
        }
    }

    @Test
    @DisplayName("a line break of another kind is a change")
    void comparesLineBreaks() {
        try (Fixture fixture = new Fixture("a\nb", "")) {
            fixture.put(FIRST, "a\r\nb");
            assertThat(fixture.changed(FIRST)).hasSize(1);
        }
    }

    @Test
    @DisplayName("a document that is open is never loaded, and one that opens meanwhile ends the request")
    void leavesOpenDocuments() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            fixture.open(FIRST, "abcd");
            fixture.loaded.clear();
            assertThat(fixture.changed(FIRST)).isEmpty();
            assertThat(fixture.loaded).isEmpty();

            fixture.disk.put(SECOND, () -> {
                fixture.open(SECOND, "abc");
                return new LoadedFile(SourceText.of(SECOND.value(), "abc"), List.of());
            });
            assertThatThrownBy(() -> fixture.changed(SECOND))
                    .isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                            assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
            assertThat(fixture.reported).isEmpty();
        }
    }

    @Test
    @DisplayName("a cancelled request loads nothing more and changes nothing")
    void obeysCancellation() {
        try (Fixture fixture = new Fixture("abc", "abc"); CancellationSource source = CancellationSource.create()) {
            final RequestScope scope = fixture.scope(source.token());
            fixture.loaded.clear();
            fixture.disk.put(FIRST, () -> {
                source.cancel();
                throw new IllegalStateException("interrupted");
            });

            assertThatThrownBy(() -> fixture.check().changed(
                    List.of(fixture.file(FIRST), fixture.file(SECOND)), scope)).isInstanceOf(CancelledException.class);
            assertThatThrownBy(() -> fixture.check().changed(List.of(fixture.file(SECOND)), scope))
                    .isInstanceOf(CancelledException.class);
            assertThat(fixture.loaded).containsExactly(FIRST);
            assertThat(fixture.reported).isEmpty();
        }
    }

    @Test
    @DisplayName("a session that closes while the change is reported ends the request as cancelled")
    void survivesClosingSession() {
        try (Fixture fixture = new Fixture("abc", "abc"); CancellationSource source = CancellationSource.create()) {
            fixture.put(FIRST, "changed");
            final List<FileId> files = List.of(fixture.file(FIRST));

            assertThatThrownBy(() -> new ClosedFileCheck(fixture::load, paths -> {
                source.cancel();
                throw new IllegalStateException("the analysis host is closed");
            }).changed(files, fixture.scope(source.token()))).isInstanceOf(CancelledException.class);
            assertThatThrownBy(() -> new ClosedFileCheck(fixture::load, paths -> {
                throw new IllegalStateException("callback broke");
            }).changed(files, fixture.scope(Cancellation.NONE))).hasMessage("callback broke");
        }
    }

    @Test
    @DisplayName("missing arguments are rejected")
    void rejectsNull() {
        try (Fixture fixture = new Fixture("a", "b")) {
            final RequestScope scope = fixture.scope(Cancellation.NONE);
            assertThatThrownBy(() -> new ClosedFileCheck(null, paths -> { }))
                    .isInstanceOf(NullPointerException.class).hasMessage("loader");
            assertThatThrownBy(() -> new ClosedFileCheck(fixture::load, null))
                    .isInstanceOf(NullPointerException.class).hasMessage("diskChanged");
            assertThatThrownBy(() -> fixture.check().changed(null, scope))
                    .isInstanceOf(NullPointerException.class).hasMessage("files");
            assertThatThrownBy(() -> fixture.check().changed(List.of(), null))
                    .isInstanceOf(NullPointerException.class).hasMessage("context");
        }
    }

    /**
     * Owns a host whose two files come from a disk in memory.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Fixture implements AutoCloseable {

        /**
         * Answers of the disk by path.
         */
        @NotNull
        private final Map<VfsPath, Supplier<LoadedFile>> disk = new ConcurrentHashMap<>();

        /**
         * Loaded paths in order, those of the host included.
         */
        @NotNull
        private final List<VfsPath> loaded = new ArrayList<>();

        /**
         * Reported changes in order.
         */
        @NotNull
        private final List<List<VfsPath>> reported = new ArrayList<>();

        /**
         * Analysis host.
         */
        @NotNull
        private final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(this::load).build();

        /**
         * Open documents.
         */
        @NotNull
        private final DocumentStore documents = new DocumentStore((code, args) -> {
        });

        /**
         * Lets the host read both files.
         *
         * @param first text of the first file
         * @param second text of the second file
         */
        private Fixture(@NotNull final String first, @NotNull final String second) {
            this.put(FIRST, first);
            this.put(SECOND, second);
            this.host.apply(WorkspaceChange.builder().diskChanged(FIRST).diskChanged(SECOND).build());
            this.host.snapshot().text(this.file(FIRST));
            this.host.snapshot().text(this.file(SECOND));
        }

        /**
         * Writes one file to the disk without a report.
         *
         * @param path the file
         * @param text its text
         */
        private void put(@NotNull final VfsPath path, @NotNull final String text) {
            this.disk.put(path, () -> new LoadedFile(SourceText.of(path.value(), text), List.of()));
        }

        /**
         * Opens one file in the editor.
         *
         * @param path the file
         * @param text its text in the editor
         */
        private void open(@NotNull final VfsPath path, @NotNull final String text) {
            this.host.apply(Objects.requireNonNull(this.documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(path.value(), "tiny", 1, text)))));
        }

        /**
         * Returns the id of a file.
         *
         * @param path the file
         * @return its id
         */
        @NotNull
        private FileId file(@NotNull final VfsPath path) {
            return Objects.requireNonNull(this.host.snapshot().fileId(path));
        }

        /**
         * Reads the disk.
         *
         * @param path the file
         * @param cancellation ignored token
         * @return answer of the disk
         */
        @Nullable
        private LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
            this.loaded.add(path);
            return this.disk.get(path).get();
        }

        /**
         * Captures a request.
         *
         * @param cancellation its token
         * @return request scope
         */
        @NotNull
        private RequestScope scope(@NotNull final Cancellation cancellation) {
            return new RequestScope(this.host.snapshot(), ClientCapabilities.empty(),
                    new ClientChannel(new LifecycleGate()), this.documents, List.of()).withCancellation(cancellation);
        }

        /**
         * Creates a check that records what it reports.
         *
         * @return the check
         */
        @NotNull
        private ClosedFileCheck check() {
            return new ClosedFileCheck(this::load, this.reported::add);
        }

        /**
         * Checks files in a new request.
         *
         * @param paths the files
         * @return changed files
         */
        @NotNull
        private List<FileId> changed(@NotNull final VfsPath... paths) {
            return this.check().changed(
                    Arrays.stream(paths).map(this::file).toList(), this.scope(Cancellation.NONE));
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
