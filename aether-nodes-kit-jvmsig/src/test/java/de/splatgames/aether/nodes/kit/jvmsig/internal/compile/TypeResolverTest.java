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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.FeaturePolicy;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SegmentSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeArgSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative conversion of deeply nested type syntax.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeResolverTest {

    /**
     * Number of generic argument levels resolved by the stack-bound regression test.
     */
    private static final int NESTING = 1_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one thousand syntax levels resolve on a 512 KiB stack")
    void resolvesDeepSyntaxIteratively() throws InterruptedException {
        final FeaturePolicy[] policies = new FeaturePolicy[SignatureFeature.values().length];
        Arrays.fill(policies, FeaturePolicy.ACCEPT);
        final CompilerSettings settings = new CompilerSettings(
                ClassOracle.platform(),
                Imports.builder().onDemand("java.util").build(),
                UnknownClassPolicy.ERROR,
                policies,
                true,
                false,
                65_536,
                1_024);
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("<test>", "String"));
        final Diagnostics diagnostics = Diagnostics.create();
        final Report report = new Report(diagnostics, unit);
        final OracleMemo memo = new OracleMemo(settings.oracle(), true);
        final EnclosingChain chain = new EnclosingChain(SignatureContext.none(), List.of(), memo, false);
        final NameResolver names = new NameResolver(settings, memo, report, List.of(), chain);
        final TypeSyntax syntax = deepSyntax();
        final AtomicReference<JvmType> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(512L * 1024L).unstarted(() -> {
            try {
                result.set(new TypeResolver(names, report, Cancellation.NONE).resolve(syntax, 0));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(diagnostics.hasErrors()).isFalse());
    }

    /**
     * Builds nested {@code List<...>} syntax bottom-up without consuming the Java call stack.
     *
     * @return the outermost named syntax
     */
    @NotNull
    private static TypeSyntax deepSyntax() {
        TypeSyntax nested = new TypeSyntax.Named(
                List.of(new SegmentSyntax("String", 0, 6, null, false)), 0, 6, 0);
        for (int level = 0; level < NESTING; level++) {
            final SegmentSyntax segment = new SegmentSyntax(
                    "List", 0, 4, List.of(new TypeArgSyntax.Type(nested)), false);
            nested = new TypeSyntax.Named(List.of(segment), 0, 6, 0);
        }
        return nested;
    }
}
