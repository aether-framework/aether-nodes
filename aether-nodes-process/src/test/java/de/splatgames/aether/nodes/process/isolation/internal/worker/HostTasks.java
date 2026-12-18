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
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies public task classes used by real child-JVM isolation tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostTasks {

    /**
     * Prevents construction of the fixture namespace.
     */
    private HostTasks() {
    }

    /**
     * Echoes one string.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EchoTask implements IsolatedTask<String, String> {

        /**
         * Public constructor used by reflective task loading.
         */
        public EchoTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the input unchanged.
         *
         * @param input input string
         * @param context task context
         * @return input string
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }

    /**
     * Terminates the worker process with a caller-selected exit code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ExitTask implements IsolatedTask<Integer, Integer> {

        /**
         * Public constructor used by reflective task loading.
         */
        public ExitTask() {
        }

        /**
         * Returns the integer input codec.
         *
         * @return integer codec
         */
        @NotNull
        @Override
        public JsonCodec<Integer> inputCodec() {
            return JsonCodecs.INT;
        }

        /**
         * Returns the integer output codec.
         *
         * @return integer codec
         */
        @NotNull
        @Override
        public JsonCodec<Integer> outputCodec() {
            return JsonCodecs.INT;
        }

        /**
         * Exits the worker before returning.
         *
         * @param input process exit code
         * @param context task context
         * @return unreachable input value
         */
        @NotNull
        @Override
        @SuppressWarnings("SystemExitOutsideMain")
        public Integer run(@NotNull final Integer input, @NotNull final TaskContext context) {
            System.exit(input);
            return input;
        }
    }

    /**
     * Retains large arrays until the worker hits its heap hard limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class HeapTask implements IsolatedTask<String, String> {

        /**
         * Public constructor used by reflective task loading.
         */
        public HeapTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Allocates retained eight-megabyte arrays until the JVM exits.
         *
         * @param input ignored input
         * @param context task context
         * @return unreachable input value
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            final List<long[]> retained = new ArrayList<>();
            while (true) {
                retained.add(new long[1 << 20]);
            }
        }
    }

    /**
     * Defines retained hidden classes until the worker hits its metaspace hard limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class MetaspaceTask implements IsolatedTask<String, String> {

        /**
         * Public constructor used by reflective task loading.
         */
        public MetaspaceTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Builds and retains unique hidden classes until the JVM exits.
         *
         * @param input ignored input
         * @param context task context
         * @return unreachable input value
         * @throws IllegalAccessException if hidden-class definition is unexpectedly denied
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context)
                throws IllegalAccessException {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final List<Class<?>> retained = new ArrayList<>();
            int index = 0;
            while (true) {
                final String name = HostTasks.class.getPackageName() + ".MetaspaceGenerated" + index++;
                final byte[] bytes = ClassFile.of().build(
                        ClassDesc.of(name), builder -> builder.withFlags(AccessFlag.FINAL));
                retained.add(lookup.defineHiddenClass(bytes, true).lookupClass());
            }
        }
    }

    /**
     * Writes its worker pid to a file and then ignores cancellation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PidFileTask implements IsolatedTask<String, String> {

        /**
         * Public constructor used by reflective task loading.
         */
        public PidFileTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Publishes the pid and spins until external process termination.
         *
         * @param input pid-file path
         * @param context task context
         * @return unreachable input value
         * @throws Exception if the pid file cannot be written
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) throws Exception {
            Files.writeString(Path.of(input), Long.toString(ProcessHandle.current().pid()));
            while (true) {
                Thread.onSpinWait();
            }
        }
    }

    /**
     * Announces startup through the task log and then ignores cancellation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class SpinTask implements IsolatedTask<String, String> {

        /**
         * Public constructor used by reflective task loading.
         */
        public SpinTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Flushes a start marker and spins forever without consulting cancellation.
         *
         * @param input ignored input
         * @param context task context
         * @return unreachable input value
         * @throws Exception if task logging fails
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) throws Exception {
            context.log().append("started" + "x".repeat(TaskLog.FLUSH_CHARS - "started".length()));
            while (true) {
                Thread.onSpinWait();
            }
        }
    }
}
