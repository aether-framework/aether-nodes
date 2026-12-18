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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Converts one failed JVM emission to the framework's diagnostic exception boundary.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=emitOrThrow :
 * try {
 *     final JvmEmitResult result = JvmEmitter.defaults().emit(
 *             ClassDesc.of("p.TooLarge"), classBuilder -> classBuilder.withMethodBody(
 *                     "big", MethodTypeDesc.of(ConstantDescs.CD_void),
 *                     ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
 *                         for (int index = 0; index < 70_000; index++) {
 *                             code.nop();
 *                         }
 *                         code.return_();
 *                     }));
 *     result.emittedOrThrow();
 *     return "emitted";
 * } catch (final JvmEmitException exception) {
 *     return exception.failure().failure() + " " + exception.failure().diagnostic().code().id();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>The exception is thrown only by {@link JvmEmitResult.Failed#emittedOrThrow()}. It retains the exact structured
 * failure and one diagnostic with no source map because the initial line-mapping strategy emits no spans. The inherited
 * eager message uses the framework's raw diagnostic rendering. Each call creates an ordinary stack-capturing exception;
 * retained state is immutable and safe to read from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticException
 */
public final class JvmEmitException extends DiagnosticException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Structured emission failure retained beside the generic diagnostic list.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final JvmEmitResult.Failed failure;

    /**
     * Creates one package-owned fail-fast boundary.
     *
     * @param failure the structured failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    JvmEmitException(@NotNull final JvmEmitResult.Failed failure) {
        super(DiagnosticList.of(List.of(Objects.requireNonNull(failure, "failure").diagnostic())), null);
        this.failure = failure;
    }

    /**
     * Returns the structured emission failure.
     *
     * @return the same immutable failed result on every call
     */
    @NotNull
    @Contract(pure = true)
    public JvmEmitResult.Failed failure() {
        return this.failure;
    }
}
