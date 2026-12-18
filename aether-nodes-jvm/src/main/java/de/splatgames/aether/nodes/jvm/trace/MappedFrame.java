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

package de.splatgames.aether.nodes.jvm.trace;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one generated JVM frame translated through its emitted line map.
 *
 * <p>{@link #className()} is the stable emitted binary name and never includes a hidden-class VM address.
 * {@link #jvmLine()} preserves the exact stack-frame line, including {@code -1} for unknown and {@code -2} for native.
 * {@link #span()} is non-null only when the emitted line map contains that number. Hidden state comes from
 * {@link Class#isHidden()} rather than name parsing.
 *
 * <p>Instances are immutable, thread-safe values with structural equality and hashing.
 *
 * @param className the stable emitted binary class name
 * @param methodName the JVM method name
 * @param jvmLine the reported JVM line number, including negative sentinel values
 * @param span the mapped guest span, or {@code null} when the line is unmapped
 * @param hidden whether the declaring VM class is hidden
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GuestTraceTranslator
 */
public record MappedFrame(@NotNull String className,
        @NotNull String methodName,
        int jvmLine,
        @Nullable Span span,
        boolean hidden) {

    /**
     * Rejects null stable class and method names while permitting an unmapped span.
     *
     * @throws NullPointerException if {@code className} or {@code methodName} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MappedFrame {
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(methodName, "methodName");
    }
}
