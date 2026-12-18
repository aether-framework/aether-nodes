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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Set;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises class-file serialization and verification over arbitrary small instruction programs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterFuzzTest {

    /**
     * Failure kinds reachable from malformed generated instruction programs.
     */
    @NotNull
    private static final Set<JvmEmitFailure> EXPECTED_FAILURES = Set.of(
            JvmEmitFailure.INVALID_CLASS,
            JvmEmitFailure.VERIFICATION_FAILED,
            JvmEmitFailure.FRAME_TOO_LARGE,
            JvmEmitFailure.CODE_TOO_LARGE);

    @FuzzTest
    void randomBodiesNeverThrow(@NotNull final byte[] data) {
        final JvmEmitter emitter = JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build();
        final JvmEmitResult result = emitter.emit(
                ClassDesc.of("fuzz.Generated"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            final Label start = code.newBoundLabel();
                            final Label end = code.newLabel();
                            final int nopCount = data.length < 2
                                    ? 0
                                    : ((Byte.toUnsignedInt(data[0]) << 8) | Byte.toUnsignedInt(data[1])) % 40_001;
                            for (int index = 0; index < nopCount; index++) {
                                code.nop();
                            }
                            final int instructionLimit = Math.min(data.length, 10_000);
                            for (int index = 2; index < instructionLimit; index++) {
                                final int value = Byte.toUnsignedInt(data[index]);
                                switch (value % 18) {
                                    case 0 -> code.iconst_0();
                                    case 1 -> code.lconst_0();
                                    case 2 -> code.aconst_null();
                                    case 3 -> code.pop();
                                    case 4 -> code.pop2();
                                    case 5 -> code.dup();
                                    case 6 -> code.swap();
                                    case 7 -> code.iadd();
                                    case 8 -> code.ladd();
                                    case 9 -> code.istore(value);
                                    case 10 -> code.iload(value);
                                    case 11 -> code.ifeq(end);
                                    case 12 -> code.ireturn();
                                    case 13 -> code.return_();
                                    case 14 -> code.athrow();
                                    case 15 -> code.goto_(start);
                                    case 16 -> code.checkcast(CD_Object);
                                    default -> code.nop();
                                }
                            }
                            code.labelBinding(end).return_();
                        }));

        switch (result) {
            case JvmEmitResult.Emitted emitted ->
                    assertThat(ClassFile.of().verify(emitted.emitted().bytes())).isEmpty();
            case JvmEmitResult.Failed failed -> assertThat(EXPECTED_FAILURES).contains(failed.failure());
        }
    }
}
