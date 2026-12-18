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

package de.splatgames.aether.nodes.jvm.define;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.VerifyPolicy;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises hidden definition over arbitrary small instruction programs emitted without pre-verification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassDefinerFuzzTest {

    @FuzzTest
    void definitionIsTotal(@NotNull final byte[] data) {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "FuzzGenerated");
        final JvmEmitResult emission = JvmEmitter.builder().verify(VerifyPolicy.NEVER).build().emit(
                name, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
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
                                    case 16 -> code.checkcast(ConstantDescs.CD_Object);
                                    default -> code.nop();
                                }
                            }
                            code.labelBinding(end).return_();
                        }));
        if (emission instanceof JvmEmitResult.Emitted emitted) {
            try {
                final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted.emitted(), null);
                assertThat(defined.type().isHidden()).isTrue();
            } catch (final ClassDefinitionException expected) {
                assertThat(expected.className()).isEqualTo(name);
            }
        }
    }
}
