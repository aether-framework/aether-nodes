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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies frame construction, slot access, parent traversal and registers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FrameTest {

    @Test
    @DisplayName("construction requires a non-null sealed layout")
    void validatesLayout() {
        final FrameLayout unsealed = new FrameLayout("open");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Frame(null, null))
                        .withMessage("layout"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> new Frame(unsealed, null))
                        .withMessage("layout of open is not sealed"));
    }

    @Test
    @DisplayName("slots and registers begin with their documented defaults")
    void initializesDefaults() {
        final FrameLayout layout = sealedLayout(1, 1);
        final Frame frame = new Frame(layout, null);

        assertAll(
                () -> assertThat(frame.layout()).isSameAs(layout),
                () -> assertThat(frame.parent()).isNull(),
                () -> assertThat(frame.get(0)).isNull(),
                () -> assertThat(frame.getLong(0)).isZero(),
                () -> assertThat(frame.returnValue()).isNull(),
                () -> assertThat(frame.returnLong()).isZero(),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL));
    }

    @Test
    @DisplayName("object and long slots retain assigned values independently")
    void readsAndWritesSlots() {
        final Frame frame = new Frame(sealedLayout(2, 2), null);
        final Object value = new Object();

        frame.set(1, value);
        frame.setLong(1, -42L);

        assertAll(
                () -> assertThat(frame.get(0)).isNull(),
                () -> assertThat(frame.get(1)).isSameAs(value),
                () -> assertThat(frame.getLong(0)).isZero(),
                () -> assertThat(frame.getLong(1)).isEqualTo(-42L));
    }

    @Test
    @DisplayName("double slots preserve NaN payloads and signed zero as raw bits")
    void preservesDoubleRawBits() {
        final Frame frame = new Frame(sealedLayout(0, 1), null);
        final long[] bits = {
                0x7ff8_0000_0000_0001L,
                0x7ff0_0000_0000_0001L,
                0xfff8_0000_0000_0abcL,
                0x8000_0000_0000_0000L
        };

        for (final long expected : bits) {
            frame.setDouble(0, Double.longBitsToDouble(expected));
            assertThat(Double.doubleToRawLongBits(frame.getDouble(0))).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("parent traversal follows exactly the requested number of links")
    void followsParentChain() {
        final FrameLayout layout = sealedLayout(0, 0);
        final Frame outer = new Frame(layout, null);
        final Frame middle = new Frame(layout, outer);
        final Frame inner = new Frame(layout, middle);

        assertAll(
                () -> assertThat(inner.parent()).isSameAs(middle),
                () -> assertThat(inner.parent(1)).isSameAs(middle),
                () -> assertThat(inner.parent(2)).isSameAs(outer));
    }

    @Test
    @DisplayName("parent traversal rejects invalid depths and short chains")
    void validatesParentDepth() {
        final FrameLayout layout = sealedLayout(0, 0);
        final Frame outer = new Frame(layout, null);
        final Frame inner = new Frame(layout, outer);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> inner.parent(0))
                        .withMessage("depth must be in 1..65535: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> inner.parent(65_536))
                        .withMessage("depth must be in 1..65535: 65536"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> inner.parent(2))
                        .withMessage("frame of layout has 1 enclosing frames, depth 2 requested"));
    }

    @Test
    @DisplayName("slot access relies on JVM array bounds checks")
    void rejectsOutOfRangeSlots() {
        final Frame frame = new Frame(sealedLayout(1, 1), null);

        assertAll(
                () -> assertThatThrownBy(() -> frame.get(-1)).isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.set(1, null)).isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.getLong(-1)).isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.setLong(1, 0L))
                        .isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.getDouble(1))
                        .isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.setDouble(-1, 0.0))
                        .isInstanceOf(ArrayIndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("return and completion registers retain assigned values without validation")
    void readsAndWritesRegisters() {
        final Frame frame = new Frame(sealedLayout(0, 0), null);
        final Object value = new Object();

        frame.returnValue(value);
        frame.returnLong(9L);
        frame.completionLabel(-7);

        assertAll(
                () -> assertThat(frame.returnValue()).isSameAs(value),
                () -> assertThat(frame.returnLong()).isEqualTo(9L),
                () -> assertThat(frame.completionLabel()).isEqualTo(-7));
        frame.returnValue(null);
        assertThat(frame.returnValue()).isNull();
    }

    @Test
    @DisplayName("zero-slot frames allocate successfully and render no guest values")
    void supportsZeroSlotLayouts() {
        final Frame frame = new Frame(sealedLayout(0, 0), null);

        assertAll(
                () -> assertThat(frame.toString())
                        .isEqualTo("Frame[layout, objectSlots=0, primitiveSlots=0]"),
                () -> assertThatThrownBy(() -> frame.get(0)).isInstanceOf(ArrayIndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> frame.getLong(0)).isInstanceOf(ArrayIndexOutOfBoundsException.class));
    }

    /**
     * Creates and seals a layout with literal sequential names for frame tests.
     *
     * @param objectSlots number of object slots to add
     * @param primitiveSlots number of primitive slots to add
     * @return the sealed layout
     */
    @NotNull
    private static FrameLayout sealedLayout(final int objectSlots, final int primitiveSlots) {
        final FrameLayout layout = new FrameLayout("layout");
        for (int slot = 0; slot < objectSlots; slot++) {
            layout.add(SlotKind.OBJECT, "o" + slot);
        }
        for (int slot = 0; slot < primitiveSlots; slot++) {
            layout.add(SlotKind.PRIMITIVE, "p" + slot);
        }
        layout.seal();
        return layout;
    }
}
