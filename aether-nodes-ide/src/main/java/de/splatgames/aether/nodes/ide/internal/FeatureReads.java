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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.query.Snapshot;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Abstracts feature-context reads over a tracked query or an untracked request snapshot.
 *
 * <p>Diagnostics providers use {@link OfQuery}, so reads become dependencies of the check-file query. Request providers
 * use {@link OfSnapshot}, so every read observes the same revision without memoizing the feature result itself. A
 * request that has to know which files its answer depends on uses {@link Logged}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public sealed interface FeatureReads permits FeatureReads.OfQuery, FeatureReads.OfSnapshot,
        FeatureReads.Logged {

    /**
     * Reads a language query through the active execution mode.
     *
     * @param <K> the query key type
     * @param <V> the query value type
     * @param query the query definition
     * @param key the non-null key
     * @return the non-null query value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key);

    /**
     * Reads workspace settings in the active revision.
     *
     * @return immutable current settings
     */
    @NotNull
    IdeSettings settings();

    /**
     * Reads the workspace folders in the active revision.
     *
     * @return immutable current folders
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<VfsPath> folders();

    /**
     * Reads effective overlay or disk text in the active revision.
     *
     * @param environment the owning host generation
     * @param file the registered file
     * @return current text and load diagnostics, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    FileTexts.CurrentText text(@NotNull final HostEnvironment environment, @NotNull final FileId file);

    /**
     * Returns cancellation for the active query or snapshot.
     *
     * @return the request-and-revision cancellation token
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Reads through one running query and records dependencies.
     *
     * @param context the running query context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfQuery(@NotNull QueryContext context) implements FeatureReads {

        /**
         * Validates the running query context.
         *
         * @throws NullPointerException if {@code context} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfQuery {
            Objects.requireNonNull(context, "context");
        }

        /**
         * Reads and tracks a nested query.
         *
         * @param <K> the query key type
         * @param <V> the query value type
         * @param query the query definition
         * @param key the non-null key
         * @return the non-null query value
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
            return this.context.get(Objects.requireNonNull(query, "query"), Objects.requireNonNull(key, "key"));
        }

        /**
         * Reads and tracks workspace settings.
         *
         * @return immutable current settings
         */
        @NotNull
        @Override
        public IdeSettings settings() {
            return this.context.input(IdeInputs.SETTINGS, IdeInputs.WORKSPACE);
        }

        /**
         * Reads and tracks the workspace folders.
         *
         * @return immutable current folders
         * @since 0.2.0
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<VfsPath> folders() {
            return this.context.input(IdeInputs.FOLDERS, IdeInputs.WORKSPACE);
        }

        /**
         * Reads and tracks effective text.
         *
         * @param environment the owning host generation
         * @param file the registered file
         * @return current text and load diagnostics, or {@code null}
         * @throws NullPointerException if an argument is {@code null}
         */
        @Nullable
        @Override
        public FileTexts.CurrentText text(@NotNull final HostEnvironment environment, @NotNull final FileId file) {
            return FileTexts.read(this.context, Objects.requireNonNull(environment, "environment"),
                    Objects.requireNonNull(file, "file"));
        }

        /**
         * Returns the running query cancellation.
         *
         * @return the active query token
         */
        @NotNull
        @Override
        public Cancellation cancellation() {
            return this.context.cancellation();
        }
    }

    /**
     * Reads through one open request snapshot without tracking a feature-result query.
     *
     * @param snapshot the open per-call snapshot
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfSnapshot(@NotNull Snapshot snapshot) implements FeatureReads {

        /**
         * Validates the open snapshot.
         *
         * @throws NullPointerException if {@code snapshot} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfSnapshot {
            Objects.requireNonNull(snapshot, "snapshot");
        }

        /**
         * Reads a memoized query through the snapshot.
         *
         * @param <K> the query key type
         * @param <V> the query value type
         * @param query the query definition
         * @param key the non-null key
         * @return the non-null query value
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
            return this.snapshot.get(Objects.requireNonNull(query, "query"), Objects.requireNonNull(key, "key"));
        }

        /**
         * Reads settings captured by the snapshot.
         *
         * @return immutable current settings
         * @throws NullPointerException if the required host input is absent
         */
        @NotNull
        @Override
        public IdeSettings settings() {
            return Objects.requireNonNull(
                    this.snapshot.inputOrNull(IdeInputs.SETTINGS, IdeInputs.WORKSPACE), "settings");
        }

        /**
         * Reads the folders captured by the snapshot.
         *
         * @return immutable current folders
         * @throws NullPointerException if the required host input is absent
         * @since 0.2.0
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<VfsPath> folders() {
            return Objects.requireNonNull(
                    this.snapshot.inputOrNull(IdeInputs.FOLDERS, IdeInputs.WORKSPACE), "folders");
        }

        /**
         * Reads effective text through the snapshot.
         *
         * @param environment the owning host generation
         * @param file the registered file
         * @return current text and load diagnostics, or {@code null}
         * @throws NullPointerException if an argument is {@code null}
         */
        @Nullable
        @Override
        public FileTexts.CurrentText text(@NotNull final HostEnvironment environment, @NotNull final FileId file) {
            return FileTexts.read(this.snapshot, Objects.requireNonNull(environment, "environment"),
                    Objects.requireNonNull(file, "file"));
        }

        /**
         * Returns snapshot request-and-revision cancellation.
         *
         * @return the active snapshot token
         */
        @NotNull
        @Override
        public Cancellation cancellation() {
            return this.snapshot.cancellation();
        }
    }

    /**
     * Reads through a snapshot and remembers the texts and queries that were asked for.
     *
     * @param reads the reads of the open snapshot
     * @param log receives every read that can depend on the text of a file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Logged(@NotNull OfSnapshot reads, @NotNull ReadLog log) implements FeatureReads {

        /**
         * Validates both components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Logged {
            Objects.requireNonNull(reads, "reads");
            Objects.requireNonNull(log, "log");
        }

        /**
         * Remembers and reads a memoized query.
         *
         * @param <K> the query key type
         * @param <V> the query value type
         * @param query the query definition
         * @param key the non-null key
         * @return the non-null query value
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
            this.log.add(Objects.requireNonNull(query, "query"), Objects.requireNonNull(key, "key"));
            return this.reads.get(query, key);
        }

        /**
         * Reads settings captured by the snapshot.
         *
         * @return immutable current settings
         */
        @NotNull
        @Override
        public IdeSettings settings() {
            return this.reads.settings();
        }

        /**
         * Reads the folders captured by the snapshot.
         *
         * @return immutable current folders
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<VfsPath> folders() {
            return this.reads.folders();
        }

        /**
         * Remembers and reads effective text.
         *
         * @param environment the owning host generation
         * @param file the registered file
         * @return current text and load diagnostics, or {@code null}
         * @throws NullPointerException if an argument is {@code null}
         */
        @Nullable
        @Override
        public FileTexts.CurrentText text(@NotNull final HostEnvironment environment, @NotNull final FileId file) {
            this.log.add(Objects.requireNonNull(file, "file"));
            return this.reads.text(environment, file);
        }

        /**
         * Returns snapshot request-and-revision cancellation.
         *
         * @return the active snapshot token
         */
        @NotNull
        @Override
        public Cancellation cancellation() {
            return this.reads.cancellation();
        }
    }
}
