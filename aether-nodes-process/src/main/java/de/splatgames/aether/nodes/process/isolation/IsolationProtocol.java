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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.process.isolation.internal.wire.DiagnosticWireCodec;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Defines protocol version one shared by isolated-worker hosts and workers.
 *
 * <h2>Messages</h2>
 * <table>
 *     <caption>Isolation protocol messages</caption>
 *     <tr><th>Direction</th><th>Method</th><th>Shape</th></tr>
 *     <tr><td>worker to host</td><td>{@value #READY}</td><td>notification containing protocol, process id and Java
 *     version</td></tr>
 *     <tr><td>host to worker</td><td>{@value #INITIALIZE}</td><td>request selecting one task and optional JSON
 *     configuration; returns an empty capability list</td></tr>
 *     <tr><td>host to worker</td><td>{@value #RUN}</td><td>request containing input, cooperative limits, deadline and
 *     source texts; returns a status, diagnostics and statistics</td></tr>
 *     <tr><td>worker to host</td><td>{@value #LOG}</td><td>notification containing one bounded text chunk</td></tr>
 *     <tr><td>host to worker</td><td>{@value #SHUTDOWN}</td><td>idempotent request returning an empty object</td></tr>
 * </table>
 *
 * <p>Run statuses are {@code completed} with a value, {@code guestFailure}, {@code budgetExceeded} with a cooperative
 * budget kind, and {@code deadlineExceeded}. Guest outcomes are successful JSON-RPC results. A task load failure uses
 * {@link #TASK_LOAD_FAILED}; a task implementation failure uses {@link #TASK_BUG}. Both codes are outside JSON-RPC and
 * Language Server Protocol reserved ranges. Cancellation uses the JSON-RPC endpoint's standard cancellation error.
 *
 * <h2>Heartbeat and JSON bounds</h2>
 * The host initiates {@code $/heartbeat} requests according to {@link #HEARTBEAT}. The worker answers on its reader
 * thread, including while its single evaluation thread is occupied, and initiates no heartbeat. Hosts decode with
 * {@link #HOST_JSON_LIMITS}. A task output nested below a run result's {@code value} member may therefore contain at
 * most 125 further JSON levels: the message envelope, result object and value itself occupy three levels.
 *
 * <p>The {@code --max-frame=} worker argument bounds only frames accepted by the worker. It does not truncate an
 * emitted completed value or an aggregate result because arbitrary JSON has no valid generic truncation. Hosts select
 * a receive limit that accommodates their task output and diagnostics.
 *
 * <p>Constants and codecs are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerMain
 */
public final class IsolationProtocol {

    /**
     * Worker-ready notification method.
     */
    public static final String READY = "aether/ready";

    /**
     * Task initialization request method.
     */
    public static final String INITIALIZE = "aether/initialize";

    /**
     * Task execution request method.
     */
    public static final String RUN = "aether/run";

    /**
     * Worker log notification method.
     */
    public static final String LOG = "aether/log";

    /**
     * Worker shutdown request method.
     */
    public static final String SHUTDOWN = "aether/shutdown";

    /**
     * JSON-RPC application error for a task loading failure.
     */
    public static final int TASK_LOAD_FAILED = -33_003;

    /**
     * JSON-RPC application error for a task implementation failure.
     */
    public static final int TASK_BUG = -33_004;

    /**
     * Current wire protocol version.
     */
    public static final int PROTOCOL_VERSION = 1;

    /**
     * Maximum number of UTF-16 log units forwarded by one run.
     */
    public static final int MAX_LOG_CHARS = 65_536;

    /**
     * Maximum number of diagnostics carried by one run result.
     */
    public static final int MAX_DIAGNOSTICS = 1_000;

    /**
     * Maximum UTF-16 units emitted and retained on decode for one message or argument value.
     */
    public static final int MAX_MESSAGE_CHARS = 4_096;

    /**
     * Default evaluation-thread stack request: 67,108,864 bytes.
     */
    public static final long DEFAULT_EVALUATION_STACK_BYTES = 67_108_864L;

    /**
     * Command-line prefix for the evaluation-thread stack size.
     */
    public static final String EVALUATION_STACK_ARGUMENT = "--eval-stack=";

    /**
     * Command-line prefix for the maximum received frame size.
     */
    public static final String MAX_FRAME_ARGUMENT = "--max-frame=";

    /**
     * Cooperative deadline margin reserved for the host to stop the worker.
     */
    @NotNull
    public static final Duration DEADLINE_MARGIN = Duration.ofMillis(100);

    /**
     * Host-initiated heartbeat policy with a one-second interval and five-second timeout.
     */
    @NotNull
    public static final HeartbeatPolicy HEARTBEAT = new HeartbeatPolicy(
            Duration.ofSeconds(1), Duration.ofSeconds(5));

    /**
     * Host receive limits with a maximum JSON depth of 128.
     */
    @NotNull
    public static final JsonLimits HOST_JSON_LIMITS = JsonLimits.defaults().withMaxDepth(128);

    /**
     * Prevents construction of the constants container.
     */
    private IsolationProtocol() {
    }

    /**
     * Creates a diagnostic codec bound to host source keys and a code registry.
     *
     * <p>The source mapping is copied in iteration order. Every unit must belong to one source map so expansion
     * locations can be mapped back to a sent root. Unknown wire codes are validated and represented as ad hoc code
     * values; registered enum codes retain their original identity.
     *
     * @param sourcesByKey host source key to worker source unit, in preferred encoding order
     * @param codes code identities accepted while decoding
     * @return a new immutable thread-safe diagnostic codec
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if a key is empty or the units do not share one source map
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static JsonCodec<Diagnostic> diagnosticCodec(@NotNull final Map<String, SourceUnit> sourcesByKey,
            @NotNull final CodeRegistry codes) {
        Objects.requireNonNull(sourcesByKey, "sourcesByKey");
        Objects.requireNonNull(codes, "codes");
        final LinkedHashMap<String, SourceUnit> copy = new LinkedHashMap<>();
        SourceMap map = null;
        for (final Map.Entry<String, SourceUnit> entry : sourcesByKey.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "sourcesByKey contains null key");
            final SourceUnit unit = Objects.requireNonNull(
                    entry.getValue(), "sourcesByKey contains null value for key " + key);
            if (key.isEmpty()) {
                throw new IllegalArgumentException("source key must not be empty");
            }
            if (map == null) {
                map = unit.map();
            } else if (unit.map() != map) {
                throw new IllegalArgumentException("all source units must belong to one source map");
            }
            copy.put(key, unit);
        }
        return new DiagnosticWireCodec(copy, codes);
    }
}
