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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies child-first isolated loading, lazy linking and public method access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolatedLoaderTest {

    @Test
    @DisplayName("batch classes cross-reference by name and load in ascending order")
    void definesCrossReferencingBatch() throws Throwable {
        final ClassDesc mainName = ClassDesc.of("generated.batch.Main");
        final ClassDesc helperName = ClassDesc.of("generated.batch.Helper");
        final EmittedClass main = DefineFixtures.integerCaller(mainName, helperName);
        final EmittedClass helper = DefineFixtures.integerConstant(helperName, "value", 7);
        final ClassDefiner.IsolatedLoader definer = (ClassDefiner.IsolatedLoader) ClassDefiner.isolatedLoader(
                IsolatedLoaderTest.class.getClassLoader());
        final DefinedBatch batch = definer.defineAll(List.of(main, helper));
        final DefinedClass definedMain = batch.get(mainName);
        final MethodHandle run = definedMain.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_int));

        assertAll(
                () -> assertThat((int) run.invokeExact()).isEqualTo(7),
                () -> assertThat(batch.classes()).extracting(value -> value.emitted().name())
                        .containsExactly(helperName, mainName),
                () -> assertThat(batch.loader().getName()).matches("aether-generated-[1-9][0-9]*"),
                () -> assertThat(definedMain.type().getClassLoader()).isSameAs(batch.loader()),
                () -> assertThat(definer.parent()).isSameAs(IsolatedLoaderTest.class.getClassLoader()),
                () -> assertThat(definer.toString()).isEqualTo(
                        "ClassDefiner.IsolatedLoader[" + IsolatedLoaderTest.class.getClassLoader() + "]"));
    }

    @Test
    @DisplayName("each batch receives a distinct registered parallel-capable loader")
    void createsDistinctParallelLoaders() {
        final ClassDefiner definer = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader());
        final DefinedBatch first = definer.defineAll(List.of());
        final DefinedBatch second = definer.defineAll(List.of());

        assertAll(
                () -> assertThat(first.loader()).isNotSameAs(second.loader()),
                () -> assertThat(first.loader().getName()).isNotEqualTo(second.loader().getName()),
                () -> assertThat(first.loader().isRegisteredAsParallelCapable()).isTrue(),
                () -> assertThat(first.classes()).isEmpty(),
                () -> assertThat(first.toString()).isEqualTo(
                        "DefinedBatch[" + first.loader().getName() + ", 0 classes]"));
    }

    @Test
    @DisplayName("a generated batch name wins over a class visible from the parent")
    void loadsBatchNameChildFirst() throws Throwable {
        final ClassDesc name = ClassDesc.of(DefineFixtures.Shadowed.class.getName());
        final EmittedClass emitted = DefineFixtures.integerConstant(name, "value", 9);
        final DefinedClass defined = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(emitted, null);
        final MethodHandle value = defined.findStatic("value", MethodTypeDesc.of(ConstantDescs.CD_int));

        assertAll(
                () -> assertThat(defined.type()).isNotSameAs(DefineFixtures.Shadowed.class),
                () -> assertThat(defined.type().getName()).isEqualTo(DefineFixtures.Shadowed.class.getName()),
                () -> assertThat((int) value.invokeExact()).isEqualTo(9));
    }

    @Test
    @DisplayName("java package names are rejected before a loader is created")
    void rejectsProhibitedPackage() {
        final EmittedClass emitted = DefineFixtures.integerConstant(
                ClassDesc.of("java.lang.GeneratedEvil"), "value", 1);
        final ClassDefiner definer = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader());

        assertThatIllegalArgumentException().isThrownBy(() -> definer.defineAll(List.of(emitted)))
                .withMessage("class java.lang.GeneratedEvil is in a prohibited package");
    }

    @Test
    @DisplayName("isolated batches reject nulls and duplicate names before loading")
    void validatesBatchInputs() {
        final ClassDefiner definer = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader());
        final EmittedClass emitted = DefineFixtures.integerConstant(
                ClassDesc.of("generated.batch.Duplicate"), "value", 1);
        final List<EmittedClass> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> definer.defineAll(null))
                        .withMessage("classes"),
                () -> assertThatNullPointerException().isThrownBy(() -> definer.defineAll(withNull)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> definer.defineAll(List.of(emitted, emitted)))
                        .withMessageContaining("Duplicate"));
    }

    @Test
    @DisplayName("a missing generated superclass reports the subclass definition")
    void reportsMissingSuperclass() {
        final ClassDesc name = ClassDesc.of("generated.missing.Child");
        final EmittedClass emitted = DefineFixtures.missingSuperclass(
                name, ClassDesc.of("generated.missing.Absent"));

        assertThatThrownBy(() -> ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                        .define(emitted, null))
                .isInstanceOfSatisfying(ClassDefinitionException.class, exception -> assertAll(
                        () -> assertThat(exception.className()).isEqualTo(name),
                        () -> assertThat(exception.getCause()).isInstanceOf(NoClassDefFoundError.class)));
    }

    @Test
    @DisplayName("isolated loading is lazy and findStatic reports deferred verification failure")
    void reportsLazyVerificationFailure() {
        final ClassDesc name = ClassDesc.of("generated.lazy.Broken");
        final EmittedClass emitted = DefineFixtures.brokenReturn(name);
        final DefinedClass defined = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(emitted, null);

        assertThatThrownBy(() -> defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_int)))
                .isInstanceOfSatisfying(ClassDefinitionException.class, exception -> assertAll(
                        () -> assertThat(exception.className()).isEqualTo(name),
                        () -> assertThat(exception.getCause()).isInstanceOf(VerifyError.class)));
    }

    @Test
    @DisplayName("public lookup rejects package-private classes and missing methods as caller misuse")
    void rejectsInaccessibleAndMissingMethods() {
        final ClassDesc hiddenName = ClassDesc.of("generated.access.PackagePrivate");
        final DefinedClass hidden = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(DefineFixtures.packagePrivate(hiddenName), null);
        final ClassDesc publicName = ClassDesc.of("generated.access.PublicClass");
        final DefinedClass visible = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(DefineFixtures.integerConstant(publicName, "value", 1), null);

        assertAll(
                () -> assertThat(hidden.lookup().lookupModes()).isZero(),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> hidden.findStatic("value", MethodTypeDesc.of(ConstantDescs.CD_int)))
                        .withMessageContaining("has no accessible static method value()I"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> visible.findStatic("absent", MethodTypeDesc.of(ConstantDescs.CD_int)))
                        .withMessageContaining("has no accessible static method absent()I"));
    }

    @Test
    @DisplayName("method descriptors resolve only through the defined class loader")
    void rejectsUnresolvableDescriptor() {
        final ClassDesc name = ClassDesc.of("generated.descriptor.PublicClass");
        final DefinedClass defined = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(DefineFixtures.integerConstant(name, "value", 1), null);
        final MethodTypeDesc missing = MethodTypeDesc.of(
                ConstantDescs.CD_int, ClassDesc.of("unavailable.Missing"));

        assertThatIllegalArgumentException().isThrownBy(() -> defined.findStatic("value", missing))
                .withMessageContaining("cannot resolve (Lunavailable/Missing;)I")
                .withCauseInstanceOf(TypeNotPresentException.class);
    }

    @Test
    @DisplayName("isolated define accepts null class data and rejects non-null data")
    void validatesClassDataAndNulls() {
        final ClassDefiner definer = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader());
        final EmittedClass emitted = DefineFixtures.integerConstant(
                ClassDesc.of("generated.data.Value"), "value", 1);

        assertAll(
                () -> assertThat(definer.define(emitted, null).type().isHidden()).isFalse(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> definer.define(emitted, "data"))
                        .withMessage("class data needs a hidden-class definer"),
                () -> assertThatNullPointerException().isThrownBy(() -> ClassDefiner.isolatedLoader(null))
                        .withMessage("parent"),
                () -> assertThatNullPointerException().isThrownBy(() -> definer.define(null, null))
                        .withMessage("emitted"));
    }

    @Test
    @DisplayName("throwable frames retain the isolated loader name and emitted line number")
    void exposesVisibleThrowableFrames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc name = ClassDesc.of("generated.trace.Throwing");
        final EmittedClass emitted = DefineFixtures.throwing(name, lines, unit.span(0, 4));
        final DefinedClass defined = ClassDefiner.isolatedLoader(IsolatedLoaderTest.class.getClassLoader())
                .define(emitted, null);
        final MethodHandle run = defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void));

        assertThatThrownBy(() -> invokeVoid(run)).isInstanceOfSatisfying(
                IllegalStateException.class, failure -> {
                    final StackTraceElement frame = failure.getStackTrace()[0];
                    assertAll(
                            () -> assertThat(frame.getClassLoaderName()).isEqualTo(
                                    defined.type().getClassLoader().getName()),
                            () -> assertThat(frame.getClassName()).isEqualTo("generated.trace.Throwing"),
                            () -> assertThat(frame.getMethodName()).isEqualTo("run"),
                            () -> assertThat(frame.getFileName()).isEqualTo("<generated>"),
                            () -> assertThat(frame.getLineNumber()).isEqualTo(1),
                            () -> assertThat(frame.toString()).contains("(<generated>:1)"));
                });
    }

    /**
     * Invokes one exactly typed void handle for throwable assertions.
     *
     * @param handle the {@code ()void} handle
     * @throws Throwable if generated execution fails
     */
    private static void invokeVoid(@NotNull final MethodHandle handle) throws Throwable {
        handle.invokeExact();
    }
}
