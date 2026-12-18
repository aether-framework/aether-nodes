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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the first endpoint or process problem observed while supervising one worker.
 *
 * <p>The alternatives preserve observations rather than classifying them immediately. Classification can therefore wait
 * boundedly for process exit and fully drained standard error before deciding whether malformed protocol bytes were
 * actually the first symptom of a JVM crash.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface SupervisorEvent permits SupervisorEvent.Violation, SupervisorEvent.FrameTooLarge,
        SupervisorEvent.Unresponsive, SupervisorEvent.Terminated, SupervisorEvent.Exited {

    /**
     * Carries a malformed or unexpected protocol observation.
     *
     * @param detail deterministic protocol detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Violation(@NotNull String detail) implements SupervisorEvent {

        /**
         * Rejects a missing detail.
         *
         * @throws NullPointerException if {@code detail} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Violation {
            Objects.requireNonNull(detail, "detail");
        }
    }

    /**
     * Carries a frame-size rejection separately from other protocol violations.
     *
     * @param detail deterministic transport detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FrameTooLarge(@NotNull String detail) implements SupervisorEvent {

        /**
         * Rejects a missing detail.
         *
         * @throws NullPointerException if {@code detail} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FrameTooLarge {
            Objects.requireNonNull(detail, "detail");
        }
    }

    /**
     * Marks a heartbeat timeout whose public meaning depends on worker readiness.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unresponsive() implements SupervisorEvent {
    }

    /**
     * Carries endpoint termination and its original optional failure.
     *
     * @param reason endpoint termination reason
     * @param cause original endpoint failure, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Terminated(@NotNull TerminationReason reason, @Nullable Throwable cause) implements SupervisorEvent {

        /**
         * Rejects a missing reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Terminated {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Marks process exit observed by a bounded host-side poll before endpoint termination was delivered.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Exited() implements SupervisorEvent {
    }
}
