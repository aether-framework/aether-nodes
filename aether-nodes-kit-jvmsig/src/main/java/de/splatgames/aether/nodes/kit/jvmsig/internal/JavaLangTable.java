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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Provides the public top-level types of the Java 25 {@code java.lang} package.
 *
 * <p>The common implicit-import names can be resolved without invoking a configured class oracle. This keeps the first
 * compilation independent of application lookup policy and avoids class loading for the most frequent names. The
 * table describes the JDK against which the framework is built; a regeneration test compares it with the running
 * runtime image.
 *
 * <h2>Thread safety</h2>
 * <p>The parsed table and its sorted name list are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassInfo
 */
@ApiStatus.Internal
public final class JavaLangTable {

    /**
     * Sorted table rows in the form {@code SimpleName K typeParameterCount}, where {@code K} is {@code C} or
     * {@code I}.
     */
    private static final String TABLE = """
            AbstractMethodError C 0
            Appendable I 0
            ArithmeticException C 0
            ArrayIndexOutOfBoundsException C 0
            ArrayStoreException C 0
            AssertionError C 0
            AutoCloseable I 0
            Boolean C 0
            BootstrapMethodError C 0
            Byte C 0
            CharSequence I 0
            Character C 0
            Class C 1
            ClassCastException C 0
            ClassCircularityError C 0
            ClassFormatError C 0
            ClassLoader C 0
            ClassNotFoundException C 0
            ClassValue C 1
            CloneNotSupportedException C 0
            Cloneable I 0
            Comparable I 1
            Deprecated I 0
            Double C 0
            Enum C 1
            EnumConstantNotPresentException C 0
            Error C 0
            Exception C 0
            ExceptionInInitializerError C 0
            Float C 0
            FunctionalInterface I 0
            IO C 0
            IllegalAccessError C 0
            IllegalAccessException C 0
            IllegalArgumentException C 0
            IllegalCallerException C 0
            IllegalMonitorStateException C 0
            IllegalStateException C 0
            IllegalThreadStateException C 0
            IncompatibleClassChangeError C 0
            IndexOutOfBoundsException C 0
            InheritableThreadLocal C 1
            InstantiationError C 0
            InstantiationException C 0
            Integer C 0
            InternalError C 0
            InterruptedException C 0
            Iterable I 1
            LayerInstantiationException C 0
            LinkageError C 0
            Long C 0
            MatchException C 0
            Math C 0
            Module C 0
            ModuleLayer C 0
            NegativeArraySizeException C 0
            NoClassDefFoundError C 0
            NoSuchFieldError C 0
            NoSuchFieldException C 0
            NoSuchMethodError C 0
            NoSuchMethodException C 0
            NullPointerException C 0
            Number C 0
            NumberFormatException C 0
            Object C 0
            OutOfMemoryError C 0
            Override I 0
            Package C 0
            Process C 0
            ProcessBuilder C 0
            ProcessHandle I 0
            Readable I 0
            Record C 0
            ReflectiveOperationException C 0
            Runnable I 0
            Runtime C 0
            RuntimeException C 0
            RuntimePermission C 0
            SafeVarargs I 0
            ScopedValue C 1
            SecurityException C 0
            SecurityManager C 0
            Short C 0
            StableValue I 1
            StackOverflowError C 0
            StackTraceElement C 0
            StackWalker C 0
            StrictMath C 0
            String C 0
            StringBuffer C 0
            StringBuilder C 0
            StringIndexOutOfBoundsException C 0
            SuppressWarnings I 0
            System C 0
            Thread C 0
            ThreadDeath C 0
            ThreadGroup C 0
            ThreadLocal C 1
            Throwable C 0
            TypeNotPresentException C 0
            UnknownError C 0
            UnsatisfiedLinkError C 0
            UnsupportedClassVersionError C 0
            UnsupportedOperationException C 0
            VerifyError C 0
            VirtualMachineError C 0
            Void C 0
            WrongThreadException C 0
            """;

    /**
     * The parsed class information keyed by exact simple name.
     */
    @NotNull
    private static final Map<String, ClassInfo> CLASSES;

    /**
     * The sorted, immutable candidate names.
     */
    @NotNull
    private static final List<String> SIMPLE_NAMES;

    static {
        final Map<String, ClassInfo> classes = new LinkedHashMap<>();
        final List<String> names = new ArrayList<>();
        for (final String line : TABLE.lines().toList()) {
            final String[] fields = line.split(" ");
            if (fields.length != 3) {
                throw malformedLine(line);
            }
            final ClassKind kind;
            if (fields[1].equals("C")) {
                kind = ClassKind.CLASS;
            } else if (fields[1].equals("I")) {
                kind = ClassKind.INTERFACE;
            } else {
                throw malformedLine(line);
            }
            final int typeParameterCount;
            try {
                typeParameterCount = Integer.parseInt(fields[2]);
            } catch (final NumberFormatException malformed) {
                throw malformedLine(line);
            }
            final ClassInfo info;
            try {
                info = ClassInfo.present("java/lang/" + fields[0], kind)
                        .nestKind(NestKind.TOP_LEVEL)
                        .typeParameterCount(typeParameterCount)
                        .build();
            } catch (final IllegalArgumentException malformed) {
                throw malformedLine(line);
            }
            if (classes.putIfAbsent(fields[0], info) != null) {
                throw malformedLine(line);
            }
            names.add(fields[0]);
        }
        CLASSES = Collections.unmodifiableMap(classes);
        SIMPLE_NAMES = List.copyOf(names);
    }

    /**
     * Prevents instantiation of the static table.
     */
    private JavaLangTable() {
    }

    /**
     * Finds an exact, case-sensitive simple name.
     *
     * @param simpleName the unqualified candidate name
     * @return the present top-level class information, or {@code null} when the name is absent
     * @throws NullPointerException if {@code simpleName} is {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public static ClassInfo find(@NotNull final String simpleName) {
        return CLASSES.get(Objects.requireNonNull(simpleName, "simpleName"));
    }

    /**
     * Returns every table key in natural String order.
     *
     * @return the immutable, duplicate-free list of simple names
     */
    @Contract(pure = true)
    @NotNull
    public static @Unmodifiable List<String> simpleNames() {
        return SIMPLE_NAMES;
    }

    /**
     * Creates the class-initialization failure for one invalid source row.
     *
     * @param line the malformed table row
     * @return an exception naming the exact row
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    private static IllegalStateException malformedLine(@NotNull final String line) {
        return new IllegalStateException("malformed java.lang table line: " + line);
    }
}
