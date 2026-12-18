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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reports whether an external build job completed or deliberately failed.
 *
 * <p>A failed outcome must carry a proof vouched for by the job context's diagnostic collector. Returning a proof from
 * another collector is reported as {@code AN0859}. The permitted outcomes are frozen; values are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JobExecutor
 */
public sealed interface JobOutcome permits JobOutcome.Succeeded, JobOutcome.Failed {

    /**
     * Reports successful completion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Succeeded() implements JobOutcome {
    }

    /**
     * Reports a deliberate failure already represented by an emitted diagnostic.
     *
     * @param proof collector-vouched error proof
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull ErrorReported proof) implements JobOutcome {

        /**
         * Rejects a missing error proof.
         *
         * @throws NullPointerException if {@code proof} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(proof, "proof");
        }
    }
}
