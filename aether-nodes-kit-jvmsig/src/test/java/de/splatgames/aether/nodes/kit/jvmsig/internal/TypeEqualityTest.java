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

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.constant.ConstantDescs;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative structural equality, including differences at deep leaves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeEqualityTest {

    @Test
    @Tag("deep-nesting")
    @DisplayName("a difference ten thousand argument levels deep is detected on a small stack")
    void detectsDeepDifference() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(
                null, TypeEqualityTest::verifyDeepDifference, "deep-type-equality", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
    }

    /**
     * Checks deep equal and unequal type trees entirely on a deliberately small-stack thread.
     */
    private static void verifyDeepDifference() {
        JvmType firstWork = ClassType.of(ConstantDescs.CD_String);
        JvmType sameWork = ClassType.of(ConstantDescs.CD_String);
        JvmType differentWork = ClassType.of(ConstantDescs.CD_Integer);
        for (int index = 0; index < 10_000; index++) {
            firstWork = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(firstWork));
            sameWork = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(sameWork));
            differentWork = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(differentWork));
        }
        final JvmType first = firstWork;
        final JvmType same = sameWork;
        final JvmType different = differentWork;

        assertAll(
                () -> assertThat(TypeEquality.types(first, same)).isTrue(),
                () -> assertThat(TypeEquality.types(first, different)).isFalse());
    }

    @Test
    @DisplayName("different primitive constants and argument forms remain unequal")
    void distinguishesNodeKinds() {
        final TypeArgument exact = TypeArgument.exact(ClassType.of(ConstantDescs.CD_String));
        final TypeArgument wildcard = TypeArgument.extendsBound(ClassType.of(ConstantDescs.CD_String));

        assertAll(
                () -> assertThat(TypeEquality.types(PrimitiveType.INT, PrimitiveType.INT)).isTrue(),
                () -> assertThat(TypeEquality.types(PrimitiveType.INT, PrimitiveType.LONG)).isFalse(),
                () -> assertThat(TypeEquality.arguments(exact, exact)).isTrue(),
                () -> assertThat(TypeEquality.arguments(exact, wildcard)).isFalse());
    }
}
