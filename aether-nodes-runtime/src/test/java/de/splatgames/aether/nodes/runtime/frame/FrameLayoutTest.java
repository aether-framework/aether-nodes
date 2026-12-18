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

package de.splatgames.aether.nodes.runtime.frame;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies frame-layout allocation, capture marks, sealing and publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FrameLayoutTest {

    @Test
    @DisplayName("slot spaces count and name declarations independently")
    void countsAndNamesSlots() {
        final FrameLayout layout = new FrameLayout("f");
        final int object = layout.add(SlotKind.OBJECT, "object");
        final int primitive = layout.add(SlotKind.PRIMITIVE, "primitive");

        assertAll(
                () -> assertThat(object).isZero(),
                () -> assertThat(primitive).isZero(),
                () -> assertThat(layout.functionName()).isEqualTo("f"),
                () -> assertThat(layout.objectSlots()).isEqualTo(1),
                () -> assertThat(layout.primitiveSlots()).isEqualTo(1),
                () -> assertThat(layout.slots(SlotKind.OBJECT)).isEqualTo(1),
                () -> assertThat(layout.slots(SlotKind.PRIMITIVE)).isEqualTo(1),
                () -> assertThat(layout.slotName(SlotKind.OBJECT, 0)).isEqualTo("object"),
                () -> assertThat(layout.slotName(SlotKind.PRIMITIVE, 0)).isEqualTo("primitive"));
    }

    @Test
    @DisplayName("capture marks begin clear and become sticky")
    void marksCapturedSlots() {
        final FrameLayout layout = new FrameLayout("f");
        layout.add(SlotKind.OBJECT, "x");

        assertThat(layout.isCaptured(SlotKind.OBJECT, 0)).isFalse();
        layout.markCaptured(SlotKind.OBJECT, 0);
        layout.markCaptured(SlotKind.OBJECT, 0);
        assertThat(layout.isCaptured(SlotKind.OBJECT, 0)).isTrue();
    }

    @Test
    @DisplayName("slot metadata rejects null kinds and every out-of-range index")
    void validatesMetadataAccess() {
        final FrameLayout layout = new FrameLayout("f");
        layout.add(SlotKind.OBJECT, "x");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> layout.slots(null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> layout.slotName(null, 0)).withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> layout.isCaptured(null, 0))
                        .withMessage("kind"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> layout.slotName(SlotKind.OBJECT, -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> layout.slotName(SlotKind.OBJECT, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> layout.isCaptured(SlotKind.PRIMITIVE, -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> layout.isCaptured(SlotKind.PRIMITIVE, 0)));
    }

    @Test
    @DisplayName("sealing publishes the final shape and rejects every later mutation")
    void sealsLayout() {
        final FrameLayout layout = new FrameLayout("f");
        layout.add(SlotKind.OBJECT, "a");
        layout.add(SlotKind.OBJECT, "b");
        layout.add(SlotKind.PRIMITIVE, "n");

        assertThat(layout.isSealed()).isFalse();
        layout.seal();

        assertAll(
                () -> assertThat(layout.isSealed()).isTrue(),
                () -> assertThat(layout.toString())
                        .isEqualTo("FrameLayout[f, objectSlots=2, primitiveSlots=1, sealed]"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> layout.add(SlotKind.OBJECT, "c"))
                        .withMessage("layout of f is sealed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> layout.markCaptured(SlotKind.OBJECT, 0))
                        .withMessage("layout of f is sealed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(layout::seal)
                        .withMessage("layout of f is sealed"));
    }

    @Test
    @DisplayName("a sealed layout is readable from another thread")
    void publishesSealedLayout() throws InterruptedException {
        final FrameLayout layout = new FrameLayout("published");
        layout.add(SlotKind.OBJECT, "value");
        layout.markCaptured(SlotKind.OBJECT, 0);
        layout.seal();
        final AtomicReference<String> observed = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread reader = new Thread(() -> {
            try {
                observed.set(layout.functionName() + ":" + layout.slotName(SlotKind.OBJECT, 0) + ":"
                        + layout.isCaptured(SlotKind.OBJECT, 0));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "frame-layout-reader");

        reader.start();
        reader.join(60_000L);

        assertAll(
                () -> assertThat(reader.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(observed.get()).isEqualTo("published:value:true"));
    }
}
