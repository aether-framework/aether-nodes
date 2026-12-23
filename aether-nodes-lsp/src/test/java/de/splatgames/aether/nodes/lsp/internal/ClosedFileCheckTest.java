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
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.assertj.core.api.ThrowableAssert;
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
import java.util.concurrent.atomic.AtomicBoolean;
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
            assertOutdated(() -> fixture.changed(SECOND));
            assertThat(fixture.reported).isEmpty();
        }
    }

    @Test
    @DisplayName("a request that edits only open documents ends too when one of them changed or closed meanwhile")
    void endsRequestOfOldRevision() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            fixture.open(FIRST, "abcd");
            final List<FileId> files = List.of(fixture.file(FIRST));
            final RequestScope opened = fixture.scope(Cancellation.NONE);
            assertThat(fixture.check().changed(files, List.of(), opened)).isEmpty();
            fixture.loaded.clear();

            fixture.open(FIRST, "x abcd");
            assertOutdated(() -> fixture.check().changed(files, List.of(), opened));

            final RequestScope changed = fixture.scope(Cancellation.NONE);
            fixture.close(FIRST);
            assertOutdated(() -> fixture.check().changed(files, List.of(), changed));
            assertThat(fixture.loaded).isEmpty();
            assertThat(fixture.reported).isEmpty();
        }
    }

    @Test
    @DisplayName("every closed file that was read is compared, also one that did not exist, until the host forgets it")
    void comparesAllReadFiles() {
        try (Fixture fixture = new Fixture("abc", null)) {
            assertThat(fixture.changedSources()).as("both are as they were read").isEmpty();
            fixture.put(FIRST, "abd");
            fixture.put(SECOND, "new");
            assertThat(fixture.changedSources()).containsExactly(fixture.file(FIRST), fixture.file(SECOND));

            fixture.disk.put(FIRST, () -> {
                throw new SecurityException("denied");
            });
            fixture.disk.put(SECOND, () -> null);
            assertThat(fixture.changedSources()).as("a file that cannot be read").containsExactly(fixture.file(FIRST));

            fixture.loader.forget(List.of(FIRST));
            assertThat(fixture.changedSources()).as("nothing depends on the first one").isEmpty();
            fixture.open(SECOND, "text");
            fixture.loaded.clear();
            assertThat(fixture.changedSources()).isEmpty();
            assertThat(fixture.loaded).as("an open document is never loaded").isEmpty();
        }
    }

    @Test
    @DisplayName("a file that was forgotten by the host alone and cannot be read now counts as changed")
    void reportsUnreadableFileWithoutKnownText() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            final AtomicBoolean readable = new AtomicBoolean(true);
            fixture.disk.put(FIRST, () -> {
                if (readable.getAndSet(false)) {
                    return new LoadedFile(SourceText.of(FIRST.value(), "abc"), List.of());
                }
                throw new SecurityException("denied");
            });
            fixture.host.apply(WorkspaceChange.builder().diskChanged(FIRST).build());
            assertThat(fixture.changedSources()).containsExactly(fixture.file(FIRST));
            assertThat(readable).as("the check read the disk before the host did").isFalse();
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
                    List.of(fixture.file(FIRST), fixture.file(SECOND)), List.of(), scope))
                    .isInstanceOf(CancelledException.class);
            assertThatThrownBy(() -> fixture.check().changed(List.of(fixture.file(SECOND)), List.of(), scope))
                    .isInstanceOf(CancelledException.class);
            assertThat(fixture.loaded).containsExactly(FIRST);
            assertThat(fixture.reported).isEmpty();
        }
    }

    @Test
    @DisplayName("sources of an edit are compared like its targets, also where no edit may go, and unread ones are not")
    void comparesSources() {
        try (Fixture fixture = new Fixture("abc", "abc")) {
            final RequestScope scope = fixture.scope(Cancellation.NONE);
            final List<FileId> edited = List.of(fixture.file(FIRST));
            final List<FileId> read = List.of(fixture.file(SECOND), fixture.file(FIRST));
            fixture.loaded.clear();
            assertThat(fixture.check().changed(edited, read, scope)).isEmpty();
            assertThat(fixture.loaded).containsExactly(FIRST, SECOND);

            fixture.put(SECOND, "changed");
            assertThat(fixture.check().changed(edited, read, scope)).containsExactly(fixture.file(SECOND));

            fixture.loaded.clear();
            assertThat(new ClosedFileCheck(new RecordingLoader(FileLoader.none()), fixture.host::revision, paths -> { })
                    .changed(List.of(), read, scope)).as("the loader read none of them").isEmpty();
        }
    }

    @Test
    @DisplayName("a session that closes while the change is reported ends the request as cancelled")
    void survivesClosingSession() {
        try (Fixture fixture = new Fixture("abc", "abc"); CancellationSource source = CancellationSource.create()) {
            fixture.put(FIRST, "changed");
            final List<FileId> files = List.of(fixture.file(FIRST));

            assertThatThrownBy(() -> new ClosedFileCheck(fixture.loader, fixture.host::revision, paths -> {
                source.cancel();
                throw new IllegalStateException("the analysis host is closed");
            }).changed(files, List.of(), fixture.scope(source.token()))).isInstanceOf(CancelledException.class);
            assertThatThrownBy(() -> new ClosedFileCheck(fixture.loader, fixture.host::revision, paths -> {
                throw new IllegalStateException("callback broke");
            }).changed(files, List.of(), fixture.scope(Cancellation.NONE))).hasMessage("callback broke");
        }
    }

    @Test
    @DisplayName("missing arguments are rejected")
    void rejectsNull() {
        try (Fixture fixture = new Fixture("a", "b")) {
            final RequestScope scope = fixture.scope(Cancellation.NONE);
            assertThatThrownBy(() -> new ClosedFileCheck(null, () -> 1, paths -> { }))
                    .isInstanceOf(NullPointerException.class).hasMessage("loader");
            assertThatThrownBy(() -> new ClosedFileCheck(fixture.loader, null, paths -> { }))
                    .isInstanceOf(NullPointerException.class).hasMessage("revision");
            assertThatThrownBy(() -> new ClosedFileCheck(fixture.loader, () -> 1, null))
                    .isInstanceOf(NullPointerException.class).hasMessage("diskChanged");
            assertThatThrownBy(() -> fixture.check().changed(null, List.of(), scope))
                    .isInstanceOf(NullPointerException.class).hasMessage("edited");
            assertThatThrownBy(() -> fixture.check().changed(List.of(), null, scope))
                    .isInstanceOf(NullPointerException.class).hasMessage("read");
            assertThatThrownBy(() -> fixture.check().changed(List.of(), List.of(), null))
                    .isInstanceOf(NullPointerException.class).hasMessage("context");
            assertThatThrownBy(() -> fixture.check().changedSources(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("context");
            assertThatThrownBy(() -> fixture.check().requireCurrent(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("context");
        }
    }

    /**
     * Requires a call to end because a document changed.
     *
     * @param call the call
     */
    private static void assertOutdated(@NotNull final ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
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
         * Loader of the host.
         */
        @NotNull
        private final RecordingLoader loader = new RecordingLoader(this::load);

        /**
         * Analysis host.
         */
        @NotNull
        private final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(this.loader).build();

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
         * @param second text of the second file, or {@code null} when it does not exist
         */
        private Fixture(@NotNull final String first, @Nullable final String second) {
            this.put(FIRST, first);
            if (second == null) {
                this.disk.put(SECOND, () -> null);
            } else {
                this.put(SECOND, second);
            }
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
         * Closes one file in the editor.
         *
         * @param path the file
         */
        private void close(@NotNull final VfsPath path) {
            this.host.apply(Objects.requireNonNull(this.documents.close(new LspDidCloseParams(
                    new LspTextDocumentIdentifier(path.value())))));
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
            return new ClosedFileCheck(this.loader, this.host::revision, this.reported::add);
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
                    Arrays.stream(paths).map(this::file).toList(), List.of(), this.scope(Cancellation.NONE));
        }

        /**
         * Checks everything the host has read in a new request.
         *
         * @return changed files
         */
        @NotNull
        private List<FileId> changedSources() {
            return this.check().changedSources(this.scope(Cancellation.NONE));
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
