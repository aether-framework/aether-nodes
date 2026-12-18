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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;

/**
 * Shares the first engine-originated cancellation reason among snapshots of one revision.
 *
 * <p>The reason transitions once from {@code null} through compare-and-set. An update and close may race, but every
 * snapshot holding the token therefore observes one stable winner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RevisionToken {

    /**
     * VarHandle implementing the first-reason transition.
     */
    @NotNull
    private static final VarHandle REASON;

    static {
        try {
            REASON = MethodHandles.lookup().findVarHandle(RevisionToken.class, "reason", CancelReason.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Revision represented by the token.
     */
    final long revision;

    /**
     * First engine-originated reason, or {@code null}.
     */
    @Nullable
    private volatile CancelReason reason;

    /**
     * Creates an uncancelled token for a positive revision.
     *
     * @param revision the represented revision
     */
    RevisionToken(final long revision) {
        this.revision = revision;
    }

    /**
     * Installs a reason only when the token is still uncancelled.
     *
     * @param reason the engine-originated cancellation reason
     * @return {@code true} only for the transition from no reason
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    boolean cancel(@NotNull final CancelReason reason) {
        return REASON.compareAndSet(this, null, Objects.requireNonNull(reason, "reason"));
    }

    /**
     * Returns the current engine-originated reason.
     *
     * @return the stable reason, or {@code null} while uncancelled
     */
    @Nullable
    CancelReason reason() {
        return this.reason;
    }
}
