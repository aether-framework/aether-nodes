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

package de.splatgames.aether.nodes.json.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies compact container-stack growth and bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContainerStackTest {

    @Test
    @DisplayName("grows past its initial capacity and preserves LIFO order")
    void growsAndPopsInOrder() {
        final ContainerStack stack = new ContainerStack();
        for (int index = 0; index < 33; index++) {
            stack.push(index % 2 == 0 ? ContainerStack.OBJECT : ContainerStack.ARRAY);
        }
        assertThat(stack.depth()).isEqualTo(33);
        for (int index = 32; index >= 0; index--) {
            assertThat(stack.pop()).isEqualTo(index % 2 == 0 ? ContainerStack.OBJECT : ContainerStack.ARRAY);
        }
        assertThat(stack.peek()).isZero();
    }

    @Test
    @DisplayName("rejects unknown kinds and popping an empty stack")
    void rejectsMisuse() {
        final ContainerStack stack = new ContainerStack();
        assertThatIllegalArgumentException().isThrownBy(() -> stack.push((byte) 3));
        assertThatIllegalStateException().isThrownBy(stack::pop);
    }
}
