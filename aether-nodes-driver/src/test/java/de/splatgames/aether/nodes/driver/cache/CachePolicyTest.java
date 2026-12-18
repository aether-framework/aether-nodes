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

package de.splatgames.aether.nodes.driver.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable cache-policy defaults and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CachePolicyTest {

    @Test
    @DisplayName("defaults match the documented cache policy")
    void defaultsMatchTheDocumentedValues() {
        final CachePolicy policy = CachePolicy.defaults();
        assertAll(
                () -> assertThat(policy.touchInterval()).isEqualTo(Duration.ofHours(1)),
                () -> assertThat(policy.trimInterval()).isEqualTo(Duration.ofHours(24)),
                () -> assertThat(policy.unusedLimit()).isEqualTo(Duration.ofDays(5)),
                () -> assertThat(policy.maxBytes()).isZero(),
                () -> assertThat(policy.verify()).isFalse(),
                () -> assertThat(policy.toString()).isEqualTo(
                        "CachePolicy[touchInterval=PT1H, trimInterval=PT24H, "
                                + "unusedLimit=PT120H, maxBytes=0, verify=false]"));
    }

    @Test
    @DisplayName("withers return new policies with one replacement")
    void withersReturnNewValues() {
        final CachePolicy original = CachePolicy.defaults();
        final CachePolicy touch = original.withTouchInterval(Duration.ofMinutes(2));
        final CachePolicy trim = original.withTrimInterval(Duration.ofMinutes(3));
        final CachePolicy unused = original.withUnusedLimit(Duration.ofMinutes(4));
        final CachePolicy size = original.withMaxBytes(5L);
        final CachePolicy verify = original.withVerify(true);
        assertAll(
                () -> assertThat(touch).isNotSameAs(original),
                () -> assertThat(touch.touchInterval()).isEqualTo(Duration.ofMinutes(2)),
                () -> assertThat(trim.trimInterval()).isEqualTo(Duration.ofMinutes(3)),
                () -> assertThat(unused.unusedLimit()).isEqualTo(Duration.ofMinutes(4)),
                () -> assertThat(size.maxBytes()).isEqualTo(5L),
                () -> assertThat(verify.verify()).isTrue(),
                () -> assertThat(original).isEqualTo(CachePolicy.defaults()),
                () -> assertThat(original.withVerify(false)).isNotSameAs(original));
    }

    @Test
    @DisplayName("zero is accepted for every interval and the byte cap")
    void acceptsZero() {
        final CachePolicy policy = CachePolicy.defaults()
                .withTouchInterval(Duration.ZERO)
                .withTrimInterval(Duration.ZERO)
                .withUnusedLimit(Duration.ZERO)
                .withMaxBytes(0L);
        assertAll(
                () -> assertThat(policy.touchInterval()).isZero(),
                () -> assertThat(policy.trimInterval()).isZero(),
                () -> assertThat(policy.unusedLimit()).isZero(),
                () -> assertThat(policy.maxBytes()).isZero());
    }

    @Test
    @DisplayName("negative intervals and byte caps are rejected with exact messages")
    void rejectsNegativeValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CachePolicy.defaults().withTouchInterval(Duration.ofNanos(-1)))
                        .withMessage("touch interval must not be negative: PT-0.000000001S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CachePolicy.defaults().withTrimInterval(Duration.ofSeconds(-2)))
                        .withMessage("trim interval must not be negative: PT-2S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CachePolicy.defaults().withUnusedLimit(Duration.ofDays(-1)))
                        .withMessage("unused limit must not be negative: PT-24H"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CachePolicy.defaults().withMaxBytes(-1L))
                        .withMessage("max bytes must not be negative: -1"));
    }

    @Test
    @DisplayName("duration withers reject null with their parameter names")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CachePolicy.defaults().withTouchInterval(null))
                        .withMessage("interval"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CachePolicy.defaults().withTrimInterval(null))
                        .withMessage("interval"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CachePolicy.defaults().withUnusedLimit(null))
                        .withMessage("limit"));
    }

    @Test
    @DisplayName("equality and hashing cover every policy field")
    void equalsAndHashCodeCoverEveryField() {
        final CachePolicy base = CachePolicy.defaults();
        final CachePolicy equal = CachePolicy.defaults();
        final CachePolicy touch = base.withTouchInterval(Duration.ofMinutes(59));
        final CachePolicy trim = base.withTrimInterval(Duration.ofHours(23));
        final CachePolicy unused = base.withUnusedLimit(Duration.ofDays(4));
        final CachePolicy size = base.withMaxBytes(1L);
        final CachePolicy verify = base.withVerify(true);
        assertAll(
                () -> assertThat(base).isEqualTo(equal),
                () -> assertThat(base.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(base).isNotEqualTo(touch),
                () -> assertThat(base).isNotEqualTo(trim),
                () -> assertThat(base).isNotEqualTo(unused),
                () -> assertThat(base).isNotEqualTo(size),
                () -> assertThat(base).isNotEqualTo(verify),
                () -> assertThat(java.util.Set.of(
                                touch.hashCode(),
                                trim.hashCode(),
                                unused.hashCode(),
                                size.hashCode(),
                                verify.hashCode())).hasSize(5));
    }
}
