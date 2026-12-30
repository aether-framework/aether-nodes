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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Executes external jobs registered under one stable non-empty name.
 *
 * <p>Names are unique in a build configuration. Returning {@code null}, throwing, or returning a failed outcome whose
 * proof is not vouched for by the supplied context reports {@code AN0859}. For a thrown exception it shows the class
 * and the message, so word the message for the user and keep data that must not be shown out of it. The driver may call
 * an executor concurrently in future releases; implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Job.External
 * @see JobOutcome
 */
@ApiStatus.OverrideOnly
public interface JobExecutor {

    /**
     * Returns the stable non-empty registration name.
     *
     * @return executor name
     */
    @NotNull
    String name();

    /**
     * Executes one matching external job.
     *
     * @param job external job value
     * @param context active job context
     * @return non-null completion outcome
     * @throws Exception if the job cannot complete; the driver reports {@code AN0859}
     */
    @Blocking
    @NotNull
    JobOutcome execute(@NotNull final Job.External job,
            @NotNull final JobContext context) throws Exception;
}
