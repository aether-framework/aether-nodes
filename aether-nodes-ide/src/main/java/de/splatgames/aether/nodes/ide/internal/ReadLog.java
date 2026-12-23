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

import de.splatgames.aether.nodes.control.ControlException;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.query.Snapshot;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Remembers what one provider call read, and finds the files behind it when somebody asks.
 *
 * <p>A text that the provider asks for itself is known at once. A query may come from a memo of an earlier request, so
 * nothing is read while the provider runs. Its files are therefore collected afterwards from the memos: every query
 * that reads a text {@linkplain FileTexts#READ_FILES leaves the file behind}.
 *
 * <p>An instance belongs to one provider call and is confined to its thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReadLog {

    /**
     * Files whose text was asked for directly.
     */
    @NotNull
    private final Set<FileId> files = new LinkedHashSet<>();

    /**
     * Queries that were asked for directly.
     */
    @NotNull
    private final Set<Root<?, ?>> queries = new LinkedHashSet<>();

    /**
     * Creates an empty log.
     */
    ReadLog() {
    }

    /**
     * Remembers a file whose text was asked for.
     *
     * @param file the registered file, also one without a text
     */
    void add(@NotNull final FileId file) {
        this.files.add(file);
    }

    /**
     * Remembers a query whose result was asked for.
     *
     * @param <K> the query key type
     * @param query the query definition
     * @param key the key
     */
    <K> void add(@NotNull final QueryDef<K, ?> query, @NotNull final K key) {
        this.queries.add(new Root<>(query, key));
    }

    /**
     * Names every file that the logged reads depend on.
     *
     * <p>A query that failed leaves no memo to look into. A provider that went on without its result may still depend
     * on any file, so all files of the host are named then. A fatal diagnostic and a control signal, such as an
     * exceeded budget, leave a query as they are and count as a failure too.
     *
     * @param snapshot the open snapshot of the provider call
     * @param environment the owning host generation
     * @param receiver receives the files, some of them more than once
     * @throws QueryCancelledException if the request or revision is cancelled
     */
    void report(@NotNull final Snapshot snapshot, @NotNull final HostEnvironment environment,
                @NotNull final Consumer<? super FileId> receiver) {
        this.files.forEach(receiver);
        try {
            this.queries.forEach(query -> query.report(snapshot, receiver));
        } catch (final QueryException | FatalDiagnosticException | ControlException ignored) {
            final CancelReason reason = snapshot.cancelReason();
            if (reason != null) {
                throw QueryCancelledException.of(reason);
            }
            environment.registry().files().forEach(receiver);
        }
    }

    /**
     * Names one query that a provider asked for.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the query definition
     * @param key the key
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Root<K, V>(@NotNull QueryDef<K, V> query, @NotNull K key) {

        /**
         * Names the files that the query and everything below it read.
         *
         * @param snapshot the open snapshot
         * @param receiver receives the files
         * @throws QueryException if the query failed
         * @throws FatalDiagnosticException if the query ended with a fatal diagnostic
         * @throws ControlException if a budget or a cancellation ended the query
         */
        private void report(@NotNull final Snapshot snapshot, @NotNull final Consumer<? super FileId> receiver) {
            snapshot.accumulated(this.query, this.key, FileTexts.READ_FILES).forEach(receiver);
        }
    }
}
