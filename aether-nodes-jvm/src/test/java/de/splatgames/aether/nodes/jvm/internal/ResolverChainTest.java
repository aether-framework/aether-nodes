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

package de.splatgames.aether.nodes.jvm.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassHierarchyResolver;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;

import static java.lang.constant.ConstantDescs.CD_Object;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolver order, per-call caching and failure recording.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolverChainTest {

    @Test
    @DisplayName("declarations and user resolvers are consulted in fixed order")
    void resolvesInConfiguredOrder() {
        final ClassDesc declaredType = ClassDesc.of("gen.Declared");
        final ClassDesc userType = ClassDesc.of("gen.User");
        final ClassHierarchyResolver.ClassHierarchyInfo declaredInfo =
                ClassHierarchyResolver.ClassHierarchyInfo.ofClass(CD_Object);
        final ClassHierarchyResolver.ClassHierarchyInfo firstUserInfo =
                ClassHierarchyResolver.ClassHierarchyInfo.ofInterface();
        final List<String> calls = new ArrayList<>();
        final ClassHierarchyResolver declarations = type -> {
            calls.add("declared:" + type.displayName());
            return type.equals(declaredType) ? declaredInfo : null;
        };
        final ClassHierarchyResolver first = type -> {
            calls.add("first:" + type.displayName());
            return type.equals(userType) ? firstUserInfo : null;
        };
        final ClassHierarchyResolver second = type -> {
            calls.add("second:" + type.displayName());
            return ClassHierarchyResolver.ClassHierarchyInfo.ofClass(CD_Object);
        };
        final ClassHierarchyResolver fallback = type -> {
            calls.add("fallback:" + type.displayName());
            return null;
        };
        final ResolverChain chain = new ResolverChain(declarations, List.of(first, second), fallback);

        assertThat(chain.resolver().getClassInfo(declaredType)).isSameAs(declaredInfo);
        assertThat(chain.resolver().getClassInfo(userType)).isSameAs(firstUserInfo);

        assertThat(calls).containsExactly(
                "declared:Declared",
                "declared:User",
                "first:User");
    }

    @Test
    @DisplayName("one resolver instance caches answers and records the last miss")
    void cachesAndRecordsMissingTypes() {
        final List<ClassDesc> fallbackCalls = new ArrayList<>();
        final ClassHierarchyResolver none = type -> null;
        final ClassHierarchyResolver fallback = type -> {
            fallbackCalls.add(type);
            return null;
        };
        final ResolverChain chain = new ResolverChain(none, List.of(), fallback);
        final ClassDesc first = ClassDesc.of("gen.First");
        final ClassDesc second = ClassDesc.of("gen.Second");

        assertThat(chain.resolver()).isSameAs(chain.resolver());
        assertThat(chain.resolver().getClassInfo(first)).isNull();
        assertThat(chain.resolver().getClassInfo(first)).isNull();
        assertThat(chain.resolver().getClassInfo(second)).isNull();

        assertAll(
                () -> assertThat(fallbackCalls).containsExactly(first, second),
                () -> assertThat(chain.unresolvedType()).isEqualTo(second),
                () -> assertThat(chain.fallbackFailure()).isNull());
    }

    @Test
    @DisplayName("a cached missing lookup restores its observation after clearing")
    void restoresCachedMissingObservation() {
        final ClassHierarchyResolver none = type -> null;
        final ResolverChain chain = new ResolverChain(none, List.of(), none);
        final ClassDesc missing = ClassDesc.of("gen.Missing");

        assertThat(chain.resolver().getClassInfo(missing)).isNull();
        chain.clearLookupObservations();
        assertThat(chain.resolver().getClassInfo(missing)).isNull();
        assertThat(chain.unresolvedType()).isEqualTo(missing);
    }

    @Test
    @DisplayName("observed declaration and resolver edges reject a superclass cycle")
    void rejectsObservedSuperclassCycle() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final ClassHierarchyResolver chainDeclarations = type -> type.equals(a)
                ? ClassHierarchyResolver.ClassHierarchyInfo.ofClass(b)
                : null;
        final ClassHierarchyResolver user = type -> type.equals(b)
                ? ClassHierarchyResolver.ClassHierarchyInfo.ofClass(a)
                : null;
        final ClassHierarchyResolver none = type -> null;
        final ResolverChain chain = new ResolverChain(chainDeclarations, List.of(user), none);

        assertThat(chain.resolver().getClassInfo(a)).isNotNull();
        assertThatThrownBy(() -> chain.resolver().getClassInfo(b))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cyclic superclass hierarchy");
    }

    @Test
    @DisplayName("user resolver runtime failures and errors retain their identity")
    void rethrowsUserFailures() {
        final ClassHierarchyResolver none = type -> null;
        final IllegalStateException runtime = new IllegalStateException("user");
        final ResolverChain runtimeChain = new ResolverChain(
                none, List.of(type -> {
                    throw runtime;
                }), none);
        final AssertionError error = new AssertionError("user error");
        final ResolverChain errorChain = new ResolverChain(
                none, List.of(type -> {
                    throw error;
                }), none);
        final ClassDesc type = ClassDesc.of("gen.C");

        assertThatThrownBy(() -> runtimeChain.resolver().getClassInfo(type)).isSameAs(runtime);
        assertThatThrownBy(runtimeChain::rethrowUserFailure).isSameAs(runtime);
        assertThatThrownBy(() -> errorChain.resolver().getClassInfo(type)).isSameAs(error);
        assertThatThrownBy(errorChain::rethrowUserFailure).isSameAs(error);
    }

    @Test
    @DisplayName("fallback runtime failures become recorded unresolved lookups")
    void recordsFallbackFailures() {
        final ClassHierarchyResolver none = type -> null;
        final IllegalStateException failure = new IllegalStateException("bad resource");
        final ResolverChain chain = new ResolverChain(none, List.of(), type -> {
            throw failure;
        });
        final ClassDesc type = ClassDesc.of("gen.Bad");

        assertThat(chain.resolver().getClassInfo(type)).isNull();
        final ResolverChain.FallbackFailure recorded = chain.fallbackFailure();

        assertAll(
                () -> assertThat(chain.unresolvedType()).isEqualTo(type),
                () -> assertThat(recorded).isNotNull(),
                () -> assertThat(recorded.type()).isEqualTo(type),
                () -> assertThat(recorded.failure()).isSameAs(failure));

        chain.clearLookupObservations();
        assertAll(
                () -> assertThat(chain.unresolvedType()).isNull(),
                () -> assertThat(chain.fallbackFailure()).isNull());
    }

    @Test
    @DisplayName("constructor rejects null resolvers and list elements")
    void rejectsNullConfiguration() {
        final ClassHierarchyResolver none = type -> null;
        final List<ClassHierarchyResolver> nullElement = new ArrayList<>();
        nullElement.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new ResolverChain(null, List.of(), none))
                        .withMessage("declarations"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new ResolverChain(none, null, none))
                        .withMessage("userResolvers"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new ResolverChain(none, List.of(), null))
                        .withMessage("fallback"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new ResolverChain(none, nullElement, none)));
    }
}
