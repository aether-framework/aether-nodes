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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Aborts a snapshot read with a stable incremental cancellation reason.
 *
 * <p>Every snapshot read documents this signal. Hosts inspect {@link #reason()} and map it to their protocol: a new
 * revision normally means content modified, a request cancellation means the caller withdrew the operation, and engine
 * closure means shutdown. Catching the core {@link CancelledException} also catches this subtype.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalCancellation :
 * final CancellationSource request = CancellationSource.create();
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
 *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
 *     try (Snapshot snapshot = engine.snapshot(request.token())) {
 *         snapshot.get(LENGTH, "a.cfg");
 *         return "none";
 *     } catch (final QueryCancelledException cancelled) {
 *         return switch (cancelled.reason()) {
 *             case NEW_REVISION -> "content modified";
 *             case REQUESTED -> "request cancelled";
 *             case CLOSED -> "server shutting down";
 *         };
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #of(CancelReason)} returns one preallocated stackless instance for each reason. Suppression and the cause
 * are disabled, so the instances are safe to throw concurrently and cannot retain caller state.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and shared safely across threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Snapshot#cancelReason()
 */
@ApiStatus.Experimental
public final class QueryCancelledException extends CancelledException {

    /**
     * Serialization identity for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Shared signal for a revision invalidated by an update.
     */
    // The stackless instance has no cause or suppressed list, so sharing it cannot leak mutable throwable state.
    @SuppressWarnings("StaticAssignmentOfThrowable")
    private static final QueryCancelledException NEW_REVISION =
            new QueryCancelledException(CancelReason.NEW_REVISION);

    /**
     * Shared signal for caller-requested cancellation.
     */
    // The stackless instance has no cause or suppressed list, so sharing it cannot leak mutable throwable state.
    @SuppressWarnings("StaticAssignmentOfThrowable")
    private static final QueryCancelledException REQUESTED =
            new QueryCancelledException(CancelReason.REQUESTED);

    /**
     * Shared signal for engine closure.
     */
    // The stackless instance has no cause or suppressed list, so sharing it cannot leak mutable throwable state.
    @SuppressWarnings("StaticAssignmentOfThrowable")
    private static final QueryCancelledException CLOSED =
            new QueryCancelledException(CancelReason.CLOSED);

    /**
     * Stable reason carried by the shared signal.
     */
    @NotNull
    private final CancelReason reason;

    /**
     * Creates one stackless immutable signal.
     *
     * @param reason the non-null cancellation reason
     */
    private QueryCancelledException(@NotNull final CancelReason reason) {
        super(message(reason), false);
        this.reason = reason;
    }

    /**
     * Returns the preallocated signal for a reason.
     *
     * <p>Repeated calls for the same enum value return the same instance by identity.
     *
     * @param reason the cancellation reason
     * @return the reason's shared stackless exception
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static QueryCancelledException of(@NotNull final CancelReason reason) {
        return switch (Objects.requireNonNull(reason, "reason")) {
            case NEW_REVISION -> NEW_REVISION;
            case REQUESTED -> REQUESTED;
            case CLOSED -> CLOSED;
        };
    }

    /**
     * Returns the protocol-facing reason for the aborted snapshot read.
     *
     * @return the non-null cancellation reason
     */
    @NotNull
    @Contract(pure = true)
    public CancelReason reason() {
        return this.reason;
    }

    /**
     * Selects the fixed message for a non-null cancellation reason.
     *
     * @param reason the reason being constructed
     * @return the stable human-readable message
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    private static String message(@NotNull final CancelReason reason) {
        return switch (Objects.requireNonNull(reason, "reason")) {
            case NEW_REVISION -> "query cancelled: a new revision is being prepared";
            case REQUESTED -> "query cancelled: the request was cancelled";
            case CLOSED -> "query cancelled: the engine is closing";
        };
    }
}
