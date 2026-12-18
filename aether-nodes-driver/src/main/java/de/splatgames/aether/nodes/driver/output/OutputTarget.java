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

package de.splatgames.aether.nodes.driver.output;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Owns transactional compiler outputs for one build.
 *
 * <h2>Lifecycle</h2>
 * A target starts open. {@link #begin(String)} creates independent job buffers; committing serializes collision
 * checks and publication under the target's lock. {@link #finish()} ends the successful build, performs target-specific
 * cleanup or archive publication, and may be called exactly once. {@link #close()} is idempotent and never publishes
 * buffered or archived output by itself.
 *
 * <p><strong>Finishing is destructive for stale directory outputs.</strong> A directory target removes every path
 * recorded by an earlier run that no transaction of the current target committed. A caller that stops early because of
 * cancellation or an environment failure must close without calling {@code finish()}.
 *
 * <h2>Directory metadata</h2>
 * Directory targets keep a UTF-8 manifest at {@code .aether-nodes/outputs.json} and a write-ahead journal at
 * {@code .aether-nodes/outputs.journal}. Manifest version 1 maps portable output paths to job id, SHA-256 digest, and
 * lower-case output kind. Cleanup deletes only paths recorded there, never arbitrary directory contents.
 *
 * <h2>Thread safety and cost</h2>
 * Implementations are thread-safe and serialize begin, commit, finish, and close transitions on one private lock. A
 * transaction remains confined to one thread at a time. Commit and finish work are linear in bytes and metadata already
 * held or named by the caller and therefore have no cancellation overload.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=commitOutputs :
 * try (OutputTarget target = OutputTarget.directory(out);
 *         OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
 *     final OutputPath path = OutputPath.of("main.txt");
 *     transaction.writeString(path, "compiled\n");
 *     transaction.kind(path, OutputKind.OTHER);
 *     final CommitReport report = transaction.commit();
 *     if (!report.isSuccess()) {
 *         return List.of(report.problems().all().getFirst().message().toPlainString());
 *     }
 *     target.finish();
 *     return report.written().stream().map(OutputPath::value).toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Transaction
 */
@ApiStatus.NonExtendable
public interface OutputTarget extends AutoCloseable {

    /**
     * Creates a transactional directory target without performing I/O.
     *
     * @param root output root, which need not exist yet
     * @return new open directory target
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static OutputTarget directory(@NotNull final Path root) {
        return new DirectoryOutputTarget(Objects.requireNonNull(root, "root"));
    }

    /**
     * Creates a transactional reproducible-jar target without writing the archive.
     *
     * @param file archive path
     * @param options reproducibility and manifest options
     * @return new open jar target
     * @throws NullPointerException if {@code file} or {@code options} is {@code null}
     */
    @NotNull
    static OutputTarget jar(@NotNull final Path file, @NotNull final JarOptions options) {
        return new JarOutputTarget(
                Objects.requireNonNull(file, "file"),
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Creates an inspectable in-memory target.
     *
     * @return new empty open memory target
     */
    @NotNull
    static MemoryOutputTarget memory() {
        return new MemoryOutputTarget();
    }

    /**
     * Begins one job transaction.
     *
     * @param jobId non-empty stable job identity used in collision diagnostics and manifests
     * @return new open transaction
     * @throws NullPointerException if {@code jobId} is {@code null}
     * @throws IllegalArgumentException if {@code jobId} is empty
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    Transaction begin(@NotNull final String jobId);

    /**
     * Ends a successful build and performs target-specific cleanup or publication.
     *
     * <p>Transactions not committed before this call are discarded logically and cannot commit afterwards.
     *
     * @return removed stale paths and finish problems
     * @throws IllegalStateException if the target was already finished or closed
     */
    @Blocking
    @NotNull
    CleanupReport finish();

    /**
     * Closes the target without finishing an open build.
     *
     * <p>The operation is idempotent and never throws. Later {@link #begin(String)} and {@link #finish()} calls fail.
     */
    @Override
    void close();

    /**
     * Buffers one job's outputs and atomically claims all its portable paths at commit validation time.
     *
     * <p>A transaction is confined to one thread at a time. Commit is terminal whether it succeeds or returns problems;
     * close discards an uncommitted buffer and remains idempotent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.NonExtendable
    interface Transaction extends OutputSink, AutoCloseable {

        /**
         * Returns the stable job identity supplied to {@link OutputTarget#begin(String)}.
         *
         * @return non-empty job id
         */
        @NotNull
        String jobId();

        /**
         * Classifies a path already written by this transaction.
         *
         * <p>The last call for a path wins; paths without a call use {@link OutputKind#OTHER}.
         *
         * @param path path already written by the transaction
         * @param kind semantic output kind
         * @throws NullPointerException if {@code path} or {@code kind} is {@code null}
         * @throws IllegalArgumentException if the path was not written by this transaction
         * @throws IllegalStateException if the transaction is committed or closed
         */
        void kind(@NotNull final OutputPath path, @NotNull final OutputKind kind);

        /**
         * Validates and publishes the complete buffered path set.
         *
         * <p>File-system and collision failures are returned as diagnostics and never thrown. A successful or failed
         * commit spends the transaction.
         *
         * @return deterministic written, unchanged, digest, and problem collections
         * @throws IllegalStateException if the transaction or owning target is no longer open
         */
        @Blocking
        @NotNull
        CommitReport commit();

        /**
         * Discards an uncommitted buffer.
         *
         * <p>The operation is idempotent and never throws; closing after commit is a no-op.
         */
        @Override
        void close();
    }
}
