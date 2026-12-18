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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.tree.Traversal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves structuring and traversal remain stack-safe at extreme tree depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurerDeepNestingTest {

    @Test
    @Tag("deep-nesting")
    @DisplayName("ten-thousand-block ladder structures and traverses on a 256 KiB stack")
    void structuresDeepLadderOnSmallStack() throws InterruptedException {
        final Cfg<StructInst> cfg = StructCfgs.ladder(10_000);
        final AtomicReference<StructuredFunction> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<Integer> nodeCount = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final StructuredFunction function = Structurer.structure(
                        cfg,
                        () -> new ValueId(cfg.valueCapacity()));
                result.set(function);
                nodeCount.set(Traversal.over(StructuredFunction.shape()).size(function.root()));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "structurer-deep", 256 * 1024);
        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
        assertThat(result.get()).isNotNull();
        assertThat(result.get().labelCount()).isEqualTo(9_997);
        assertThat(nodeCount.get()).isEqualTo(59_987);
    }
}
