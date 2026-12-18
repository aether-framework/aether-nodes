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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Pairs a stable test id with one mutable control-flow graph.
 *
 * @param id stable structural id
 * @param cfg mutable graph
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TestUnit(@NotNull String id, @NotNull Cfg<PassInst> cfg) {

    /**
     * Validates the reference components used by cache tests.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    TestUnit {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(cfg, "cfg");
    }

    /**
     * Creates one complete single-block function.
     *
     * @param id stable id
     * @return the new test unit
     */
    @NotNull
    static TestUnit single(@NotNull final String id) {
        final Cfg<PassInst> cfg = Cfg.create(PassInsts.INSTANCE);
        cfg.append(cfg.entry(), new PassInst.Return());
        return new TestUnit(id, cfg);
    }

    /**
     * Creates a four-block diamond in index order entry, left, right, exit.
     *
     * @param id stable id
     * @return the new diamond unit
     */
    @NotNull
    static TestUnit diamond(@NotNull final String id) {
        final Cfg<PassInst> cfg = Cfg.create(PassInsts.INSTANCE);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        cfg.append(cfg.entry(), new PassInst.Branch(call(left), call(right)));
        cfg.append(left, new PassInst.Jump(call(exit)));
        cfg.append(right, new PassInst.Jump(call(exit)));
        cfg.append(exit, new PassInst.Return());
        return new TestUnit(id, cfg);
    }

    /**
     * Creates an entry, loop header, body and exit with one back edge.
     *
     * @param id stable id
     * @return the new loop unit
     */
    @NotNull
    static TestUnit loop(@NotNull final String id) {
        final Cfg<PassInst> cfg = Cfg.create(PassInsts.INSTANCE);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        cfg.append(cfg.entry(), new PassInst.Jump(call(header)));
        cfg.append(header, new PassInst.Branch(call(body), call(exit)));
        cfg.append(body, new PassInst.Jump(call(header)));
        cfg.append(exit, new PassInst.Return());
        return new TestUnit(id, cfg);
    }

    /**
     * Creates an empty-argument call for one target.
     *
     * @param target target block
     * @return the immutable call
     */
    @NotNull
    private static BlockCall call(@NotNull final BlockId target) {
        return new BlockCall(target, List.of());
    }
}
