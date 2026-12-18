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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one handler clause of a WebAssembly {@code try_table} instruction.
 *
 * <p>The permitted set is frozen: no additional clause record will be added. Callers may therefore switch exhaustively
 * over {@link Tag}, {@link TagRef}, {@link All} and {@link AllRef}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmTryTable :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final TagHandle failure = module.tag("failure", FuncType.of(List.of(NumType.I32), List.of()));
 * final FuncHandle check = module.function("check",
 *         FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> code
 *                 .block(BlockType.of(NumType.I32), caught -> caught
 *                         .tryTable(BlockType.empty(), List.of(new Catch.Tag(failure, caught.breakLabel())),
 *                                 body -> body.localGet(body.param(0)).throwTag(failure))
 *                         .i32Const(0)));
 * module.exportFunction("check", check);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Handler payload</h2>
 * {@link Tag} branches with the caught tag's parameters. {@link TagRef} appends a non-null {@code (ref exn)} to those
 * parameters. {@link All} branches without values, while {@link AllRef} branches with one non-null {@code (ref exn)}.
 * The target label must carry the same number of values, and each payload type must be a subtype of the corresponding
 * label type.
 *
 * <h2>Targets</h2>
 * The target is resolved in the context enclosing the {@code try_table}. It may be any label open when
 * {@link CodeBuilder#tryTable(BlockType, java.util.List, java.util.function.Consumer)} or
 * {@link CodeBuilder#beginTryTable(BlockType, java.util.List)} is called, including the top-level function label. The
 * label of the new {@code try_table} cannot be targeted because it does not exist while the clauses are resolved.
 * Ownership and openness are checked by the code builder when the clause is used.
 *
 * <h2>Thread safety</h2>
 * Every clause is immutable and thread-safe. Tag and label equality is identity-based, so generated clause equality
 * likewise distinguishes handles and labels by identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeBuilder
 * @see TagHandle
 */
public sealed interface Catch permits Catch.Tag, Catch.TagRef, Catch.All, Catch.AllRef {

    /**
     * Returns the structured-control target that receives the handler payload.
     *
     * @return the handler's branch target
     */
    @NotNull
    @Contract(pure = true)
    Label target();

    /**
     * Catches an exception with a specific tag and branches with the tag parameters.
     *
     * @param tag the tag to catch; ownership is checked when the clause is used
     * @param target the label that receives the tag parameters
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TagRef
     */
    record Tag(@NotNull TagHandle tag, @NotNull Label target) implements Catch {

        /**
         * Validates that the tag and target are present.
         *
         * @throws NullPointerException if {@code tag} or {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Tag {
            Objects.requireNonNull(tag, "tag");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Catches an exception with a specific tag and branches with its parameters and the exception reference.
     *
     * @param tag the tag to catch; ownership is checked when the clause is used
     * @param target the label that receives the parameters followed by non-null {@code (ref exn)}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Tag
     */
    record TagRef(@NotNull TagHandle tag, @NotNull Label target) implements Catch {

        /**
         * Validates that the tag and target are present.
         *
         * @throws NullPointerException if {@code tag} or {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TagRef {
            Objects.requireNonNull(tag, "tag");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Catches every exception and branches without a payload.
     *
     * @param target the label whose label type is empty
     * @author Erik Pförtner
     * @since 0.1.0
     * @see AllRef
     */
    record All(@NotNull Label target) implements Catch {

        /**
         * Validates that the target is present.
         *
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public All {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Catches every exception and branches with the exception reference.
     *
     * @param target the label that receives one non-null {@code (ref exn)}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see All
     */
    record AllRef(@NotNull Label target) implements Catch {

        /**
         * Validates that the target is present.
         *
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AllRef {
            Objects.requireNonNull(target, "target");
        }
    }
}
