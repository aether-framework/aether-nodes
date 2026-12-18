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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves raw and model rendering remain iterative on deliberately small platform-thread stacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturePrinterDeepTest {

    @Test
    @Tag("deep-nesting")
    @DisplayName("three thousand signature argument levels read and print on a 256 KiB stack")
    void readsDeepSignatureIteratively() throws InterruptedException {
        final String signature = "()" + "La<".repeat(3_000) + "TT;" + ">;".repeat(3_000);
        final AtomicReference<SignatureResult<String>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(256L * 1024L).unstarted(() -> {
            try {
                result.set(SignaturePrinter.methodSignature(
                        signature, null, SignaturePrintOptions.defaults()));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(result.get().diagnostics()).isEmpty(),
                () -> assertThat(result.get().value()).startsWith("a<a<a<").endsWith(">>>> ()"));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("three thousand programmatic type levels print on a 256 KiB stack")
    void printsDeepModelIteratively() throws InterruptedException {
        JvmType current = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassDesc descriptor = ClassDesc.ofDescriptor("La;");
        for (int depth = 0; depth < 3_000; depth++) {
            current = ClassType.parameterized(descriptor, TypeArgument.exact(current));
        }
        final JvmType type = current;
        final AtomicReference<String> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(256L * 1024L).unstarted(() -> {
            try {
                result.set(SignaturePrinter.type(type, SignaturePrintOptions.defaults()));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).startsWith("a<a<a<").endsWith(">>>>")
                        .contains("T"));
    }
}
