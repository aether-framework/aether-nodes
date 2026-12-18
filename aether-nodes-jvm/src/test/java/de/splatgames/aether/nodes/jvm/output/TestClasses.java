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

package de.splatgames.aether.nodes.jvm.output;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;

/**
 * Emits minimal classes through the public JVM emitter for output tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestClasses {

    /**
     * Prevents construction of the test factory.
     */
    private TestClasses() {
    }

    /**
     * Emits one minimal class with the supplied internal JVM name.
     *
     * @param internalName internal class name
     * @return complete emitted class
     */
    @NotNull
    static EmittedClass named(@NotNull final String internalName) {
        return JvmEmitter.defaults()
                .emit(ClassDesc.ofInternalName(internalName), classBuilder -> { })
                .emittedOrThrow();
    }
}
