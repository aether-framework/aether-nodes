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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies per-call oracle memoization and SPI answer validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OracleMemoTest {

    @Test
    @DisplayName("lookup calls the oracle once per exact internal name")
    void memoizesAnswers() {
        final AtomicInteger calls = new AtomicInteger();
        final OracleMemo memo = new OracleMemo(internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        }, false);

        final ClassInfo first = memo.lookup("a/C");
        final ClassInfo second = memo.lookup("a/C");

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(memo.javaLang("String")).isNull());
    }

    @Test
    @DisplayName("declarations replace prior answers and suppress later oracle calls")
    void declaresAuthoritativeMetadata() {
        final AtomicInteger calls = new AtomicInteger();
        final OracleMemo memo = new OracleMemo(internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        }, false);
        final ClassInfo declared = ClassInfo.present("a/C", ClassKind.CLASS).build();

        assertThat(memo.lookup("a/C").status()).isEqualTo(
                de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus.ABSENT);
        memo.declare(declared);

        assertAll(
                () -> assertThat(memo.lookup("a/C")).isSameAs(declared),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("enabled java.lang lookup uses built-in metadata without consulting the oracle")
    void usesJavaLangTable() {
        final AtomicInteger calls = new AtomicInteger();
        final OracleMemo memo = new OracleMemo(internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        }, true);

        assertAll(
                () -> assertThat(memo.javaLang("String")).isNotNull()
                        .extracting(ClassInfo::internalName).isEqualTo("java/lang/String"),
                () -> assertThat(memo.javaLang("NotAJavaLangType")).isNull(),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("broken null and wrong-name oracle answers are rejected as illegal state")
    @SuppressWarnings("NullAway")
    void rejectsBrokenOracleAnswers() {
        final OracleMemo nullMemo = new OracleMemo(_ -> null, false);
        final OracleMemo wrongMemo = new OracleMemo(_ -> ClassInfo.present(
                "other/C", ClassKind.CLASS).build(), false);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> nullMemo.lookup("a/C"))
                        .withMessage("class oracle returned null for a/C"),
                () -> assertThatIllegalStateException().isThrownBy(() -> wrongMemo.lookup("a/C"))
                        .withMessage("class oracle returned other/C for requested name a/C"));
    }

    @Test
    @DisplayName("constructor and lookup reject null references")
    void rejectsNullArguments() {
        final OracleMemo memo = new OracleMemo(ClassInfo::unknown, false);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new OracleMemo(null, false))
                        .withMessage("oracle"),
                () -> assertThatNullPointerException().isThrownBy(() -> memo.lookup(null))
                        .withMessage("internalName"),
                () -> assertThatNullPointerException().isThrownBy(() -> memo.declare(null))
                        .withMessage("info"),
                () -> assertThatNullPointerException().isThrownBy(() -> memo.javaLang(null))
                        .withMessage("simpleName"));
    }
}
