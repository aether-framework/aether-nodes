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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.format.comment.PlacedComment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies marker identity semantics, deterministic hashes and document equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentMarkerTest {

    @Test
    @DisplayName("markers compare through placed-comment identity and hash deterministically")
    void followsCommentIdentity() {
        final CommentMap map = CommentMap.build(
                CommentTestLanguage.parse("a = 1 # c\n").root(),
                CommentTestLanguage.comments(), CommentRule.defaults());
        final PlacedComment comment = map.all().getFirst();
        final CommentMarker first = new CommentMarker(comment);
        final CommentMarker second = new CommentMarker(comment);
        final PlacedComment rebuilt = CommentMap.build(
                map.root(), CommentTestLanguage.comments(), CommentRule.defaults()).all().getFirst();

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).isNotEqualTo(new CommentMarker(rebuilt)),
                () -> assertThat(first.hashCode()).isEqualTo(comment.hashCode()),
                () -> assertThat(Docs.annotated(first, Docs.text("# c")))
                        .isEqualTo(Docs.annotated(second, Docs.text("# c"))));
    }

    @Test
    @DisplayName("constructor rejects a null comment by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComment() {
        assertThatNullPointerException().isThrownBy(() -> new CommentMarker(null)).withMessage("comment");
    }
}
