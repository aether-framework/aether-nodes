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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;

/**
 * Combines one revision token with one request token and latches the first observed reason.
 *
 * <p>Revision cancellation is examined before request cancellation on every unlatch observation. The explicit
 * {@link #checkCancelled()} override preserves the reason-carrying exception rather than the core shared signal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SnapshotToken implements Cancellation {

    /**
     * VarHandle implementing first-observation latching.
     */
    @NotNull
    private static final VarHandle LATCHED;

    static {
        try {
            LATCHED = MethodHandles.lookup().findVarHandle(SnapshotToken.class, "latched", CancelReason.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Engine token shared by snapshots opened on the same revision.
     */
    @NotNull
    private final RevisionToken revisionToken;

    /**
     * Caller-owned request token.
     */
    @NotNull
    private final Cancellation request;

    /**
     * First reason observed by this snapshot.
     */
    @Nullable
    private volatile CancelReason latched;

    /**
     * Creates an unlatch token over two non-null components.
     *
     * @param revisionToken the shared revision token
     * @param request the caller request token
     * @throws NullPointerException if an argument is {@code null}
     */
    SnapshotToken(@NotNull final RevisionToken revisionToken, @NotNull final Cancellation request) {
        this.revisionToken = Objects.requireNonNull(revisionToken, "revisionToken");
        this.request = Objects.requireNonNull(request, "request");
    }

    /**
     * Returns and latches the first reason observable in revision-first order.
     *
     * @return the stable reason, or {@code null} while neither component is cancelled
     */
    @Nullable
    CancelReason reason() {
        final CancelReason current = this.latched;
        if (current != null) {
            return current;
        }
        final CancelReason candidate;
        final CancelReason revisionReason = this.revisionToken.reason();
        if (revisionReason != null) {
            candidate = revisionReason;
        } else if (this.request.isCancelled()) {
            candidate = CancelReason.REQUESTED;
        } else {
            return null;
        }
        final CancelReason witness = (CancelReason) LATCHED.compareAndExchange(this, null, candidate);
        return witness == null ? candidate : witness;
    }

    /**
     * Reports whether a reason can be observed and latches it as a side effect.
     *
     * @return {@code true} when {@link #reason()} is non-null
     */
    @Override
    public boolean isCancelled() {
        return this.reason() != null;
    }

    /**
     * Throws the shared reason-carrying signal when cancelled.
     *
     * @throws QueryCancelledException if revision or request cancellation is observable
     */
    @Override
    public void checkCancelled() {
        final CancelReason reason = this.reason();
        if (reason != null) {
            throw QueryCancelledException.of(reason);
        }
    }

    /**
     * Returns the bounded revision and latched-or-observable reason summary.
     *
     * @return the token summary
     */
    @NotNull
    @Override
    public String toString() {
        final CancelReason reason = this.reason();
        return "SnapshotToken[revision=" + this.revisionToken.revision
                + ", reason=" + (reason == null ? "none" : reason) + "]";
    }
}
