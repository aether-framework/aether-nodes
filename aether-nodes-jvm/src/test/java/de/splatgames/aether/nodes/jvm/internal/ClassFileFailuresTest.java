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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;

import static java.lang.constant.ConstantDescs.CD_int;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins JDK class-file exception classification and bounded text utilities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassFileFailuresTest {

    @Test
    @DisplayName("classification recognizes code length boundaries")
    void classifiesCodeLengthMessages() {
        final ClassFileFailures.Classification empty = ClassFileFailures.classify(
                new IllegalArgumentException("Code length 0 is outside the allowed range in m()void"), null);
        final ClassFileFailures.Classification boundary = ClassFileFailures.classify(
                new IllegalArgumentException("Code length 65536 is outside the allowed range in big()void"), null);
        final ClassFileFailures.Classification large = ClassFileFailures.classify(
                new IllegalArgumentException("Code length 70001 is outside the allowed range in big()void"), null);

        assertAll(
                () -> assertThat(empty.failure()).isSameAs(JvmEmitFailure.INVALID_CLASS),
                () -> assertThat(empty.size()).isEqualTo(-1),
                () -> assertThat(boundary.failure()).isSameAs(JvmEmitFailure.CODE_TOO_LARGE),
                () -> assertThat(boundary.method()).isEqualTo("big()void"),
                () -> assertThat(boundary.size()).isEqualTo(65_536),
                () -> assertThat(large.failure()).isSameAs(JvmEmitFailure.CODE_TOO_LARGE),
                () -> assertThat(large.method()).isEqualTo("big()void"),
                () -> assertThat(large.size()).isEqualTo(70_001));
    }

    @Test
    @DisplayName("classification recognizes both constant-pool overflow spellings")
    void classifiesConstantPoolMessages() {
        assertAll(
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("65536 is not a valid index. Entry: f65532"), null)
                        .failure()).isSameAs(JvmEmitFailure.CONSTANT_POOL_OVERFLOW),
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("80007 is not a valid index. Entry: Code"), null)
                        .failure()).isSameAs(JvmEmitFailure.CONSTANT_POOL_OVERFLOW),
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("Constant pool is too large 65536"), null)
                        .failure()).isSameAs(JvmEmitFailure.CONSTANT_POOL_OVERFLOW),
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("0 is not a valid index. Entry: bad"), null)
                        .failure()).isSameAs(JvmEmitFailure.INVALID_CLASS));
    }

    @Test
    @DisplayName("classification requires a recorded descriptor for unresolved types")
    void classifiesRecordedUnresolvedTypes() {
        final ClassDesc missing = ClassDesc.of("gen.Missing");

        assertAll(
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("Could not resolve class Missing"), missing)
                        .failure()).isSameAs(JvmEmitFailure.UNRESOLVED_TYPE),
                () -> assertThat(ClassFileFailures.classify(
                                new IllegalArgumentException("Could not resolve class Missing"), null)
                        .failure()).isSameAs(JvmEmitFailure.INVALID_CLASS),
                () -> assertThat(ClassFileFailures.classify(
                                new ClassCastException("wrong\ncomplete detail"), null).headline())
                        .isEqualTo("wrong"),
                () -> assertThat(ClassFileFailures.classify(new IllegalStateException(), null).headline())
                        .isEqualTo("IllegalStateException"));
    }

    @Test
    @DisplayName("firstLine stops at either line ending and preserves complete surrogate pairs")
    void boundsFirstLines() {
        final String boundaryPair = "a".repeat(511) + "😀" + "b";

        assertAll(
                () -> assertThat(ClassFileFailures.firstLine("first\nsecond", 512)).isEqualTo("first"),
                () -> assertThat(ClassFileFailures.firstLine("first\rsecond", 512)).isEqualTo("first"),
                () -> assertThat(ClassFileFailures.firstLine("first\r\nsecond", 512)).isEqualTo("first"),
                () -> assertThat(ClassFileFailures.firstLine(boundaryPair, 512))
                        .isEqualTo("a".repeat(511)),
                () -> assertThat(ClassFileFailures.firstLine(boundaryPair, 513))
                        .isEqualTo("a".repeat(511) + "😀"),
                () -> assertThat(ClassFileFailures.firstLine("abc", 0)).isEmpty(),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> ClassFileFailures.firstLine("x", -1))
                        .withMessage("maxUnits must be non-negative: -1"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ClassFileFailures.firstLine(null, 1))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("hidden-class address suffixes are removed without changing lookalike text")
    void removesHiddenClassAddresses() {
        assertAll(
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "Could not initialize class p.C/0x0000000033044000"))
                        .isEqualTo("Could not initialize class p.C"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "    p/V+0x0000000033041000.run()I @1: ireturn"))
                        .isEqualTo("    p/V.run()I @1: ireturn"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "class p.Gen_0x0000000033041000$$Lambda/0x0000000033042000 "
                                        + "cannot be cast to class q.X"))
                        .isEqualTo("class p.Gen$$Lambda cannot be cast to class q.X"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "Broken+0x000000008f048800.run()I"))
                        .isEqualTo("Broken.run()I"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "Could not initialize class Init/0x000000008f049400"))
                        .isEqualTo("Could not initialize class Init"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "Could not initialize class pk.main-1/0x000000007a048400"))
                        .isEqualTo("Could not initialize class pk.main-1"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses(
                                "offset x+0x1F exceeds limit, ratio 3/0x10"))
                        .isEqualTo("offset x exceeds limit, ratio 3"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses("ratio /0x"))
                        .isEqualTo("ratio /0x"),
                () -> assertThat(ClassFileFailures.withoutHiddenClassAddresses("a/0x1g"))
                        .isEqualTo("a/0x1g"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ClassFileFailures.withoutHiddenClassAddresses(null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("hidden address normalization handles deeply segmented nominal names without stack growth")
    void normalizesDeeplySegmentedHiddenNames() {
        final String segments = "a/".repeat(2_000);
        final String normalized = ClassFileFailures.withoutHiddenClassAddresses(
                segments + "Deep/0x000000008f048800");

        assertThat(normalized).endsWith("a/Deep").doesNotContain("0x");
    }

    @Test
    @DisplayName("summaries stay on one bounded line and preserve surrogate pairs")
    void boundsSummaries() {
        final String boundaryPair = "a".repeat(4) + "😀" + "bbb";

        assertAll(
                () -> assertThat(ClassFileFailures.summarize("short", 8)).isEqualTo("short"),
                () -> assertThat(ClassFileFailures.summarize("first\nsecond", 8)).isEqualTo("first..."),
                () -> assertThat(ClassFileFailures.summarize("123456789", 8)).isEqualTo("12345..."),
                () -> assertThat(ClassFileFailures.summarize(boundaryPair, 8)).isEqualTo("aaaa..."),
                () -> assertThat(ClassFileFailures.summarize("long", 2)).isEqualTo(".."),
                () -> assertThat(ClassFileFailures.summarize("long", 0)).isEmpty(),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> ClassFileFailures.summarize("x", -1))
                        .withMessage("maxUnits must be non-negative: -1"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ClassFileFailures.summarize(null, 1))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("binary names and dump names preserve separators while escaping unsafe units")
    void convertsAndEscapesNames() {
        assertAll(
                () -> assertThat(ClassFileFailures.binaryName(ClassDesc.of("java.util.Map$Entry")))
                        .isEqualTo("java.util.Map$Entry"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> ClassFileFailures.binaryName(CD_int)),
                () -> assertThat(ClassFileFailures.escapeDumpName("p/a b")).isEqualTo("p/a%0020b"),
                () -> assertThat(ClassFileFailures.escapeDumpName("./../A-$_b"))
                        .isEqualTo("%002E/%002E%002E/A-$_b"),
                () -> assertThat(ClassFileFailures.escapeDumpName("p/é")).isEqualTo("p/%00E9"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> ClassFileFailures.escapeDumpName("p//C")),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ClassFileFailures.escapeDumpName(null))
                        .withMessage("internalName"));
    }
}
