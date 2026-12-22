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

package de.splatgames.aether.nodes.runtime.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies evaluation thread identity, inheritance and lazy executor configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationThreadsTest {

    @Test
    @DisplayName("the factory creates distinct named daemon platform threads without inherited values")
    void factoryCreatesIsolatedPlatformThreads() throws InterruptedException {
        final InheritableThreadLocal<String> inherited = new InheritableThreadLocal<>();
        inherited.set("caller");
        try {
            final ThreadFactory factory = EvaluationThreads.factory(1_048_576L);
            final AtomicReference<String> observed = new AtomicReference<>();
            final Thread first = factory.newThread(() -> observed.set(inherited.get()));
            final Thread second = factory.newThread(() -> {
                // No work is needed; construction pins its distinct identity.
            });

            first.start();
            first.join(60_000L);

            assertAll(
                    () -> assertThat(first.isAlive()).as("evaluation thread ended within two seconds").isFalse(),
                    () -> assertThat(first.isDaemon()).isTrue(),
                    () -> assertThat(first.isVirtual()).isFalse(),
                    () -> assertThat(first.getName()).startsWith(EvaluationThreads.NAME_PREFIX),
                    () -> assertThat(second.getName()).startsWith(EvaluationThreads.NAME_PREFIX),
                    () -> assertThat(second.getName()).isNotEqualTo(first.getName()),
                    () -> assertThat(observed.get()).isNull());
        } finally {
            inherited.remove();
        }
    }

    @Test
    @DisplayName("the executor starts lazily and uses fixed timeout-enabled workers")
    void executorHasExpectedConfiguration() throws Exception {
        final ThreadPoolExecutor executor = EvaluationThreads.executor(2, 1_048_576L);
        try {
            assertAll(
                    () -> assertThat(executor.getCorePoolSize()).isEqualTo(2),
                    () -> assertThat(executor.getMaximumPoolSize()).isEqualTo(2),
                    () -> assertThat(executor.allowsCoreThreadTimeOut()).isTrue(),
                    () -> assertThat(executor.getKeepAliveTime(TimeUnit.SECONDS)).isEqualTo(60L),
                    () -> assertThat(executor.getPoolSize()).isZero());

            final Future<String> workerName = executor.submit(() -> Thread.currentThread().getName());

            assertThat(workerName.get(60L, TimeUnit.SECONDS)).startsWith(EvaluationThreads.NAME_PREFIX);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60L, TimeUnit.SECONDS))
                    .as("evaluation executor terminated within two seconds")
                    .isTrue();
        }
    }

    @Test
    @DisplayName("thread factories and executors reject non-positive bounds")
    void rejectsNonPositiveArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EvaluationThreads.factory(0L))
                        .withMessage("stackSize must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EvaluationThreads.executor(0, 1L))
                        .withMessage("maxThreads must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EvaluationThreads.executor(1, 0L))
                        .withMessage("stackSize must be positive: 0"));
    }
}
