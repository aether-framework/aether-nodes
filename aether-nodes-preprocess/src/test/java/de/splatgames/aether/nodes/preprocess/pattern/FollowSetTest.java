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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.kind.KindSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies follow-set validation, defensive copying, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FollowSetTest {

    @Test
    @DisplayName("follow sets snapshot allowed texts and expose membership counts")
    void snapshotsAllowedTexts() {
        final Set<String> texts = new HashSet<>(Set.of(",", ";"));
        final FollowSet follow = new FollowSet(
                "expr", KindSet.of(MiniRules.kind(MiniRules.Kind.COMMA)), texts);
        texts.clear();

        assertAll(
                () -> assertThat(follow.allowedTexts()).containsExactlyInAnyOrder(",", ";"),
                () -> assertThat(follow.toString()).isEqualTo("FollowSet[expr, 1 kinds, 2 texts]"),
                () -> assertThat(new FollowSet(
                        "x".repeat(63) + "😀tail",
                        KindSet.empty(MiniRules.KINDS.registry()), Set.of()).toString())
                        .isEqualTo("FollowSet[" + "x".repeat(63) + "…, 0 kinds, 0 texts]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new FollowSet("", KindSet.empty(MiniRules.KINDS.registry()), Set.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FollowSet(null, KindSet.empty(MiniRules.KINDS.registry()), Set.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FollowSet("expr", null, Set.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FollowSet("expr", KindSet.empty(MiniRules.KINDS.registry()), null)));
    }
}
