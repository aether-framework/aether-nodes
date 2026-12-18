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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.io.Serial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies registry-backed and public-lookup task loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskLoaderTest {

    /**
     * Static-initialization sentinel property.
     */
    private static final String SENTINEL = TaskLoaderTest.class.getName() + ".initialized";

    @Test
    void loadsRegistryValuesAndReportsLookupFailures() throws Exception {
        final TaskLoader loader = TaskLoader.of(TaskRegistry.builder()
                .add("ok", EchoTask::new)
                .add("null", () -> null)
                .build());
        assertAll(
                () -> assertThat(loader.load("ok")).isInstanceOf(EchoTask.class),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> loader.load("missing"))
                        .withMessageContaining("missing"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.load("null")),
                () -> assertThatNullPointerException().isThrownBy(() -> TaskLoader.of(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.load(null)));
    }

    @Test
    void reflectivelyConstructsPublicTask() throws Exception {
        final TaskLoader loader = TaskLoader.reflective(TaskLoaderTest.class.getClassLoader());
        assertThat(loader.load(EchoTask.class.getName())).isInstanceOf(EchoTask.class);
    }

    @Test
    void rejectsTypeBeforeTriggeringItsStaticInitializer() {
        System.clearProperty(SENTINEL);
        final TaskLoader loader = TaskLoader.reflective(TaskLoaderTest.class.getClassLoader());
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> loader.load(NotATask.class.getName()))
                        .withMessageContaining(NotATask.class.getName()),
                () -> assertThat(System.getProperty(SENTINEL)).isNull());
    }

    @Test
    void preservesReflectiveFailureTypes() {
        final TaskLoader loader = TaskLoader.reflective(TaskLoaderTest.class.getClassLoader());
        assertAll(
                () -> assertThatExceptionOfType(ClassNotFoundException.class)
                        .isThrownBy(() -> loader.load("missing.NoSuchTask")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> loader.load(TaskType.class.getName())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> loader.load(AbstractTask.class.getName())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> loader.load(HiddenTask.class.getName())),
                () -> assertThatExceptionOfType(IllegalAccessException.class)
                        .isThrownBy(() -> loader.load(NoNoArgumentTask.class.getName())),
                () -> assertThatExceptionOfType(ConstructorFailure.class)
                        .isThrownBy(() -> loader.load(ConstructorThrowingTask.class.getName())),
                () -> assertThatThrownBy(() -> loader.load(InitializerThrowingTask.class.getName()))
                        .isInstanceOf(ExceptionInInitializerError.class));
    }

    /**
     * Public task accepted by public lookup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EchoTask implements IsolatedTask<String, String> {

        /**
         * Public no-argument constructor.
         */
        public EchoTask() {
        }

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
         * Returns the supplied input.
         *
         * @param input decoded input
         * @param context run context
         * @return the unchanged input
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }

    /**
     * A public task interface is not constructible.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface TaskType extends IsolatedTask<String, String> {
    }

    /**
     * A public abstract task is not constructible.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public abstract static class AbstractTask implements IsolatedTask<String, String> {

        /**
         * Public constructor that must not be looked up for an abstract task.
         */
        public AbstractTask() {
        }
    }

    /**
     * Package-private nested task rejected before lookup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class HiddenTask extends EchoBase {
    }

    /**
     * Public task without a public no-argument constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NoNoArgumentTask extends EchoBase {

        /**
         * Public constructor requiring an argument.
         *
         * @param ignored unused fixture argument
         */
        public NoNoArgumentTask(final int ignored) {
        }
    }

    /**
     * Public task whose constructor reports its own failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ConstructorThrowingTask extends EchoBase {

        /**
         * Throws the fixture failure.
         */
        public ConstructorThrowingTask() {
            throw new ConstructorFailure();
        }
    }

    /**
     * Public task whose class initialization fails.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class InitializerThrowingTask extends EchoBase {

        static {
            if (System.nanoTime() != Long.MIN_VALUE) {
                throw new IllegalStateException("initializer");
            }
        }

        /**
         * Public constructor reached only after class initialization.
         */
        public InitializerThrowingTask() {
        }
    }

    /**
     * Non-task whose initializer must not run during rejection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NotATask {

        static {
            System.setProperty(SENTINEL, "yes");
        }

        /**
         * Public constructor that must not be looked up.
         */
        public NotATask() {
        }
    }

    /**
     * Reusable task implementation for reflective edge fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public abstract static class EchoBase implements IsolatedTask<String, String> {

        /**
         * Constructor for subclasses.
         */
        protected EchoBase() {
        }

        /**
         * Returns the string input codec.
         *
         * @return shared string codec
         */
        @NotNull
        @Override
        public final JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return shared string codec
         */
        @NotNull
        @Override
        public final JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the supplied input.
         *
         * @param input decoded input
         * @param context run context
         * @return the unchanged input
         */
        @NotNull
        @Override
        public final String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }

    /**
     * Distinct constructor failure type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConstructorFailure extends RuntimeException {

        /**
         * Serialization identity for the fixture failure.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates the fixture failure without a message.
         */
        private ConstructorFailure() {
        }
    }
}
