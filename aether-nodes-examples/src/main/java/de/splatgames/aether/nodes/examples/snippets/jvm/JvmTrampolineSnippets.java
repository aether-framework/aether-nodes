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

package de.splatgames.aether.nodes.examples.snippets.jvm;

import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.trampoline.Trampolines;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.IntBinaryOperator;
import java.util.function.ToIntFunction;

/**
 * Supplies complete method-handle trampoline examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmTrampolineSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JvmTrampolineSnippets() {
    }

    /**
     * Implements and invokes an exact integer addition target.
     *
     * @return the literal result {@code 42}
     * @throws ReflectiveOperationException if the public static target lookup fails
     */
    public static int implementTrampoline() throws ReflectiveOperationException {
        // @formatter:off
        // @start region="implementTrampoline"
        final MethodHandle add = MethodHandles.lookup().findStatic(
                Math.class, "addExact", MethodType.methodType(int.class, int.class, int.class));
        final IntBinaryOperator operator = Trampolines.implement(
                DefinerAnchor.framework(), IntBinaryOperator.class, add);
        return operator.applyAsInt(40, 2);
        // @end
        // @formatter:on
    }

    /**
     * Adapts a string-specific parser to a generic interface's erased descriptor.
     *
     * @return the literal result {@code 42}
     * @throws ReflectiveOperationException if the public static target lookup fails
     */
    public static int adaptTrampolineTarget() throws ReflectiveOperationException {
        // @formatter:off
        // @start region="adaptTrampolineTarget"
        final MethodHandle parse = MethodHandles.lookup().findStatic(
                Integer.class, "parseInt", MethodType.methodType(int.class, String.class));
        @SuppressWarnings("unchecked")
        final ToIntFunction<String> parser = Trampolines.implement(
                DefinerAnchor.framework(), ToIntFunction.class,
                parse.asType(MethodType.methodType(int.class, Object.class)));
        return parser.applyAsInt("42");
        // @end
        // @formatter:on
    }
}
