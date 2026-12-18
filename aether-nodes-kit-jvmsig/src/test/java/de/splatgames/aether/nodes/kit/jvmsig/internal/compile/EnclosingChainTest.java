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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded enclosing metadata alignment and static-instance reachability.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnclosingChainTest {

    @Test
    @DisplayName("inner levels align with declaring-to-enclosing parameter frames")
    void alignsInnerLevels() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("p/O", ClassKind.CLASS).nestKind(NestKind.TOP_LEVEL).build(),
                ClassInfo.present("p/O$Mid", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/O").build(),
                ClassInfo.present("p/O$Mid$Leaf", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/O$Mid").build()));
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$Mid$Leaf;"))
                .build();
        final List<List<TypeParameter>> levels = List.of(
                List.of(TypeParameter.unbounded("L")),
                List.of(TypeParameter.unbounded("M")),
                List.of(TypeParameter.unbounded("O")));

        final EnclosingChain chain = new EnclosingChain(
                context, levels, new OracleMemo(oracle, false), false);

        assertAll(
                () -> assertThat(chain.levels()).extracting(EnclosingChain.Level::internalName)
                        .containsExactly("p/O$Mid$Leaf", "p/O$Mid", "p/O"),
                () -> assertThat(chain.levels()).extracting(EnclosingChain.Level::inner)
                        .containsExactly(true, true, false),
                () -> assertThat(chain.levels()).extracting(EnclosingChain.Level::reachableWithInstance)
                        .containsExactly(true, true, true),
                () -> assertThat(chain.levels().get(1).typeParameters()).extracting(TypeParameter::name)
                        .containsExactly("M"));
    }

    @Test
    @DisplayName("static context erects an instance barrier at every level")
    void appliesStaticBarrier() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("p/O", ClassKind.CLASS).nestKind(NestKind.TOP_LEVEL).build(),
                ClassInfo.present("p/O$In", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/O").build()));
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$In;"))
                .build();

        final EnclosingChain contextStatic = new EnclosingChain(
                SignatureContext.builder().declaringClass(ClassDesc.ofDescriptor("Lp/O$In;"))
                        .staticMember(true).build(),
                List.of(), new OracleMemo(oracle, false), false);
        final EnclosingChain syntaxStatic = new EnclosingChain(
                context, List.of(), new OracleMemo(oracle, false), true);

        assertAll(
                () -> assertThat(contextStatic.levels()).extracting(EnclosingChain.Level::reachableWithInstance)
                        .containsOnly(false),
                () -> assertThat(syntaxStatic.levels()).extracting(EnclosingChain.Level::reachableWithInstance)
                        .containsOnly(false));
    }

    @Test
    @DisplayName("class-header chains use declared nesting and header reachability rules")
    void buildsClassHeaderChain() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("p/O", ClassKind.CLASS).nestKind(NestKind.TOP_LEVEL)
                        .typeParameterCount(1).build(),
                ClassInfo.present("p/O$New", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/O").build()));
        final OracleMemo memo = new OracleMemo(oracle, false);
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$New;"))
                .constructorShape(de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape.PLAIN)
                .build();
        final List<List<TypeParameter>> levels = List.of(
                List.of(), List.of(TypeParameter.unbounded("A")));

        final EnclosingChain inner = EnclosingChain.forClassHeader(
                context, "p/O$New", levels, memo, false);
        final EnclosingChain nested = EnclosingChain.forClassHeader(
                context, "p/O$New", levels, memo, true);

        assertAll(
                () -> assertThat(inner.headerScope()).isTrue(),
                () -> assertThat(inner.levels()).extracting(EnclosingChain.Level::inner)
                        .containsExactly(true, false),
                () -> assertThat(inner.levels()).extracting(EnclosingChain.Level::reachableWithInstance)
                        .containsExactly(true, true),
                () -> assertThat(nested.levels()).extracting(EnclosingChain.Level::reachableWithInstance)
                        .containsExactly(false, false),
                () -> assertThat(inner.fromLevel(1).headerScope()).isTrue(),
                () -> assertThat(inner.fromLevel(1).levels()).extracting(EnclosingChain.Level::internalName)
                        .containsExactly("p/O"));
    }

    @Test
    @DisplayName("broken outer cycles stop without repeating a class")
    void stopsOuterCycles() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("p/A", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/B").build(),
                ClassInfo.present("p/B", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("p/A").build()));
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/A;"))
                .build();

        final EnclosingChain chain = new EnclosingChain(
                context, List.of(), new OracleMemo(oracle, false), false);

        assertThat(chain.levels()).extracting(EnclosingChain.Level::internalName)
                .containsExactly("p/A", "p/B");
    }
}
