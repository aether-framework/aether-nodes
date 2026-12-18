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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.runtime.AbortKind;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the isolated task's public launcher contract without starting a child process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfScriptTaskTest {

    @Test
    @DisplayName("the task exposes a public no-argument constructor and raw JSON codecs")
    void exposesWorkerTaskContract() {
        final ConfScriptTask task = new ConfScriptTask();

        assertAll(
                () -> assertDoesNotThrow(() -> ConfScriptTask.class.getConstructor()),
                () -> assertSame(JsonCodecs.RAW, task.inputCodec()),
                () -> assertSame(JsonCodecs.RAW, task.outputCodec()));
    }

    @Test
    @DisplayName("the compact worker class path can load the task and launcher")
    void workerSpecContainsRequiredClasses() {
        final WorkerSpec spec = ConfIsolation.spec().build();

        assertAll(
                () -> assertTrue(spec.classPath().canLoad(ConfScriptTask.class.getName())),
                () -> assertTrue(spec.classPath().canLoad(WorkerMain.class.getName())),
                () -> assertTrue(spec.classPath().entries().size() <= 5,
                        () -> "worker class path entries: " + spec.classPath().entries()));
    }

    @Test
    @DisplayName("an exhausted task deadline becomes a time-budget outcome before evaluator limits are constructed")
    void exhaustedTaskDeadlineBecomesTimeBudgetExceeded() {
        final Duration taskDeadline = Duration.ofSeconds(1);
        final BudgetExceededException exception = assertThrows(
                BudgetExceededException.class,
                () -> ConfScriptTask.evaluationDeadline(0L, taskDeadline));

        assertAll(
                () -> assertEquals(Duration.ofNanos(1L), ConfScriptTask.evaluationDeadline(1L, taskDeadline)),
                () -> assertEquals(BudgetDimension.TIME, exception.dimension()),
                () -> assertEquals(1_000L, exception.limit()),
                () -> assertEquals("isolated task", exception.label()));
    }

    @Test
    @DisplayName("runtime abort kinds map exhaustively to cooperative isolation budgets")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void mapsCooperativeAbortKinds() {
        assertAll(
                () -> assertEquals(BudgetKind.STEPS, ConfScriptTask.cooperativeBudgetKind(AbortKind.STEPS)),
                () -> assertEquals(BudgetKind.CALL_DEPTH, ConfScriptTask.cooperativeBudgetKind(AbortKind.CALL_DEPTH)),
                () -> assertEquals(BudgetKind.ALLOCATION, ConfScriptTask.cooperativeBudgetKind(AbortKind.ALLOCATION)),
                () -> assertEquals(BudgetKind.OUTPUT, ConfScriptTask.cooperativeBudgetKind(AbortKind.OUTPUT)),
                () -> assertEquals(BudgetKind.CYCLE, ConfScriptTask.cooperativeBudgetKind(AbortKind.CYCLE)),
                () -> assertNull(ConfScriptTask.cooperativeBudgetKind(AbortKind.DEADLINE)),
                () -> assertNull(ConfScriptTask.cooperativeBudgetKind(AbortKind.CANCELLED)),
                () -> assertThrows(NullPointerException.class, () -> ConfScriptTask.cooperativeBudgetKind(null)));
    }
}
