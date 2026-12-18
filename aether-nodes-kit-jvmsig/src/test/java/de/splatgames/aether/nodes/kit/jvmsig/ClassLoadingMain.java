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

package de.splatgames.aether.nodes.kit.jvmsig;

import org.jetbrains.annotations.NotNull;

import java.lang.constant.MethodTypeDesc;

/**
 * Runs one descriptor or generic-signature path in an isolated class-loading probe JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ClassLoadingMain {

    /**
     * Prevents instantiation of the child-process entry point.
     */
    private ClassLoadingMain() {
        throw new AssertionError("no instances");
    }

    /**
     * Prints the selected compilation result so the parent can verify both execution and class-load logging.
     *
     * @param arguments optional {@code signature} selector
     */
    public static void main(@NotNull final String[] arguments) {
        if (arguments.length > 0 && arguments[0].equals("signature")) {
            System.out.println(JavaSignatures.method("void foo(String s, int[] a)")
                    .methodSignature().signatureString());
        } else {
            System.out.println(JavaSignatures.methodType("void foo(String s, int[] a)").descriptorString());
            System.out.println(JavaSignatures.toJavaLike(
                    MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[I)V")));
        }
    }
}
