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

package de.splatgames.aether.nodes.process.isolation.task;

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable keyed task registries and reusable builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskRegistryTest {

    @Test
    void snapshotsInsertionOrderAndSupportsBuilderReuse() {
        final Supplier<IsolatedTask<?, ?>> first = DummyTask::new;
        final Supplier<IsolatedTask<?, ?>> second = DummyTask::new;
        final TaskRegistry.Builder builder = TaskRegistry.builder().add("first", first);
        final TaskRegistry initial = builder.build();
        final TaskRegistry extended = builder.add("second", second).build();
        assertAll(
                () -> assertThat(initial.keys()).containsExactly("first"),
                () -> assertThat(extended.keys()).containsExactly("first", "second"),
                () -> assertThat(extended.contains("first")).isTrue(),
                () -> assertThat(extended.contains("absent")).isFalse(),
                () -> assertThat(extended.factory("first")).isSameAs(first),
                () -> assertThat(extended.factory("absent")).isNull(),
                () -> assertThat(extended).hasToString("TaskRegistry[keys=2]"));
    }

    @Test
    void rejectsInvalidAndDuplicateKeys() {
        final TaskRegistry.Builder builder = TaskRegistry.builder().add("task", DummyTask::new);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.add(null, DummyTask::new)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.add("other", null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.add("", DummyTask::new)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.add("task", DummyTask::new))
                        .withMessageContaining("task"));
    }

    /**
     * Minimal registry value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DummyTask implements IsolatedTask<String, String> {

        /**
         * Returns the string input codec.
         *
         * @return shared string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return shared string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the supplied input unchanged.
         *
         * @param input decoded input
         * @param context run context
         * @return supplied input
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }
}
