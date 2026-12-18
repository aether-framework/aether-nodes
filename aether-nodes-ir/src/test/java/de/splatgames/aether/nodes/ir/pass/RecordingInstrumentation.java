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

package de.splatgames.aether.nodes.ir.pass;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Records instrumentation events in synchronized callback order for assertions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingInstrumentation implements PassInstrumentation {

    /**
     * Mutable event ledger guarded by itself.
     */
    @NotNull
    private final ArrayList<String> events = new ArrayList<>();

    /**
     * Records a before-pass event.
     *
     * @param pass pass name
     * @param unit active unit
     */
    @Override
    public void beforePass(@NotNull final String pass, @NotNull final Object unit) {
        this.record("beforePass:" + pass);
    }

    /**
     * Records an after-pass event.
     *
     * @param pass pass name
     * @param unit active unit
     * @param nanos body duration
     * @param preserved returned claim
     */
    @Override
    public void afterPass(@NotNull final String pass,
            @NotNull final Object unit,
            final long nanos,
            @NotNull final PreservedAnalyses preserved) {
        this.record("afterPass:" + pass);
    }

    /**
     * Records an abrupt-pass event.
     *
     * @param pass pass name
     * @param unit active unit
     * @param failure stopping failure
     */
    @Override
    public void afterPassFailed(@NotNull final String pass,
            @NotNull final Object unit,
            @NotNull final Throwable failure) {
        this.record("afterPassFailed:" + pass);
    }

    /**
     * Records an analysis cache miss.
     *
     * @param analysis analysis name
     * @param unit active unit
     */
    @Override
    public void beforeAnalysis(@NotNull final String analysis, @NotNull final Object unit) {
        this.record("beforeAnalysis:" + analysis);
    }

    /**
     * Records a completed analysis computation.
     *
     * @param analysis analysis name
     * @param unit active unit
     * @param nanos computation duration
     */
    @Override
    public void afterAnalysis(@NotNull final String analysis,
            @NotNull final Object unit,
            final long nanos) {
        this.record("afterAnalysis:" + analysis);
    }

    /**
     * Returns an immutable snapshot of the event ledger.
     *
     * @return events in callback order
     */
    @NotNull
    List<String> events() {
        synchronized (this.events) {
            return List.copyOf(this.events);
        }
    }

    /**
     * Appends one event under the ledger monitor.
     *
     * @param event event text
     */
    private void record(@NotNull final String event) {
        synchronized (this.events) {
            this.events.add(event);
        }
    }
}
