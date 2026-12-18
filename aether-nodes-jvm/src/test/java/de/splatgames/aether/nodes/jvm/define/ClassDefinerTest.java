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
import de.splatgames.aether.nodes.jvm.JvmCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies hidden-class definition, options, class data and eager linkage failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassDefinerTest {

    @Test
    @DisplayName("a hidden class executes through its full-privilege original lookup")
    void definesAndInvokesHiddenClass() throws Throwable {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "HiddenIncrement");
        final EmittedClass emitted = DefineFixtures.increment(name);
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
        final MethodHandle handle = defined.findStatic(
                "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long));

        assertAll(
                () -> assertThat(defined.type().isHidden()).isTrue(),
                () -> assertThat(defined.lookup().hasFullPrivilegeAccess()).isTrue(),
                () -> assertThat(defined.lookup().lookupClass()).isSameAs(defined.type()),
                () -> assertThat((long) handle.invokeExact(41L)).isEqualTo(42L),
                () -> assertThat(defined.emitted()).isSameAs(emitted),
                () -> assertThat(defined.toString()).isEqualTo(
                        "DefinedClass[de.splatgames.aether.nodes.jvm.define.HiddenIncrement, hidden]"));
    }

    @Test
    @DisplayName("non-null class data is available through the standard class-data bootstrap")
    void definesHiddenClassWithClassData() throws Throwable {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass emitted = DefineFixtures.classData(
                ClassDesc.of(anchor.packageName(), "HiddenData"));
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, "DATA");
        final MethodHandle handle = defined.findStatic(
                "data", MethodTypeDesc.of(ConstantDescs.CD_Object));

        assertThat((Object) handle.invokeExact()).isEqualTo("DATA");
    }

    @Test
    @DisplayName("hidden definition validates the emitted package before entering the VM")
    void rejectsForeignPackage() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass emitted = DefineFixtures.increment(ClassDesc.of("other.Foreign"));

        assertThatIllegalArgumentException().isThrownBy(
                        () -> ClassDefiner.hidden(anchor).define(emitted, null))
                .withMessage("class other.Foreign must be in package de.splatgames.aether.nodes.jvm.define "
                        + "of the anchor de.splatgames.aether.nodes.jvm.define.EmptyAnchor "
                        + "to be defined as a hidden class");
    }

    @Test
    @DisplayName("hidden definition converts eager verification failure to AN0729 without a VM address")
    void reportsBrokenHiddenClass() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass emitted = DefineFixtures.brokenReturn(
                ClassDesc.of(anchor.packageName(), "BrokenHidden"));

        assertThatThrownBy(() -> ClassDefiner.hidden(anchor).define(emitted, null))
                .isInstanceOfSatisfying(ClassDefinitionException.class, exception -> assertAll(
                        () -> assertThat(exception.className()).isEqualTo(emitted.name()),
                        () -> assertThat(exception.getCause()).isInstanceOf(VerifyError.class),
                        () -> assertThat(exception.toDiagnostic().code()).isSameAs(JvmCodes.DEFINITION_FAILED),
                        () -> assertThat(exception.toDiagnostic().message().toPlainString())
                                .contains("Bad type on operand stack")
                                .doesNotContain("0x"),
                        () -> assertThat(exception.toDiagnostic().notes()).hasSizeGreaterThanOrEqualTo(2),
                        () -> assertThat(exception.toDiagnostic().notes())
                                .allSatisfy(note -> assertThat(note.message().toPlainString()).doesNotContain("0x")),
                        () -> assertThat(exception.toDiagnostic().notes().getLast().message().toPlainString())
                                .contains("VerifyPolicy.ALWAYS"),
                        () -> assertThat(exception.getMessage())
                                .isEqualTo(exception.toDiagnostic().message().toPlainString())));
    }

    @Test
    @DisplayName("definition does not initialize generated code and active use reports both VM failure phases")
    void defersStaticInitialization() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass emitted = DefineFixtures.failingInitializer(
                ClassDesc.of(anchor.packageName(), "FailingInitializer"));
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
        final MethodHandle handle = defined.findStatic(
                "value", MethodTypeDesc.of(ConstantDescs.CD_int));

        assertAll(
                () -> assertThatThrownBy(() -> invokeInt(handle))
                        .isInstanceOf(ExceptionInInitializerError.class)
                        .hasCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("clinit boom"),
                () -> assertThatThrownBy(() -> invokeInt(handle))
                        .isInstanceOf(NoClassDefFoundError.class)
                        .hasMessageContaining("Could not initialize class"));
    }

    @Test
    @DisplayName("hidden options are copied, unmodifiable and rendered in name order")
    void copiesOptions() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final Set<MethodHandles.Lookup.ClassOption> source = EnumSet.of(
                MethodHandles.Lookup.ClassOption.STRONG,
                MethodHandles.Lookup.ClassOption.NESTMATE);
        final ClassDefiner.Hidden definer = (ClassDefiner.Hidden) ClassDefiner.hidden(anchor, source);
        source.clear();

        assertAll(
                () -> assertThat(definer.anchor()).isSameAs(anchor),
                () -> assertThat(definer.options()).containsExactlyInAnyOrder(
                        MethodHandles.Lookup.ClassOption.NESTMATE,
                        MethodHandles.Lookup.ClassOption.STRONG),
                () -> assertThatThrownBy(
                                () -> definer.options().add(MethodHandles.Lookup.ClassOption.NESTMATE))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(definer.toString()).isEqualTo(
                        "ClassDefiner.Hidden[de.splatgames.aether.nodes.jvm.define.EmptyAnchor, "
                                + "[NESTMATE, STRONG]]"));
    }

    @Test
    @DisplayName("hidden batches reject nulls and duplicate names before definition")
    void validatesHiddenBatchInputs() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final ClassDefiner definer = ClassDefiner.hidden(anchor);
        final EmittedClass emitted = DefineFixtures.increment(
                ClassDesc.of(anchor.packageName(), "Duplicate"));
        final Set<MethodHandles.Lookup.ClassOption> nullOption = new HashSet<>();
        nullOption.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ClassDefiner.hidden(null))
                        .withMessage("anchor"),
                () -> assertThatNullPointerException().isThrownBy(() -> ClassDefiner.hidden(anchor, null))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> ClassDefiner.hidden(anchor, nullOption)),
                () -> assertThatNullPointerException().isThrownBy(() -> definer.define(null, null))
                        .withMessage("emitted"),
                () -> assertThatNullPointerException().isThrownBy(() -> definer.defineAll(null))
                        .withMessage("classes"),
                () -> assertThatNullPointerException().isThrownBy(() -> definer.defineAll(listWithNull())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> definer.defineAll(List.of(emitted, emitted)))
                        .withMessageContaining("Duplicate"));
    }

    @Test
    @DisplayName("a hidden batch returns every definition in binary-name order")
    void definesOrderedHiddenBatch() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final ClassDesc baseName = ClassDesc.of(anchor.packageName(), "HiddenBatch");
        final ClassDesc extendedName = ClassDesc.of(anchor.packageName(), "HiddenBatch1");
        final DefinedBatch batch = ClassDefiner.hidden(anchor).defineAll(List.of(
                DefineFixtures.increment(extendedName), DefineFixtures.increment(baseName)));

        assertAll(
                () -> assertThat(batch.classes()).extracting(defined -> defined.emitted().name())
                        .containsExactly(baseName, extendedName),
                () -> assertThat(batch.get(baseName)).isSameAs(batch.classes().getFirst()),
                () -> assertThat(batch.get(extendedName)).isSameAs(batch.classes().getLast()),
                () -> assertThat(batch.loader()).isSameAs(anchor.anchorClass().getClassLoader()),
                () -> assertThat(batch.classes()).allMatch(defined -> defined.type().isHidden()));
    }

    @Test
    @DisplayName("a later foreign hidden-batch member is rejected before an earlier member reaches the VM")
    void validatesEveryHiddenBatchPackageBeforeDefinition() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass broken = DefineFixtures.brokenReturn(
                ClassDesc.of(anchor.packageName(), "PreflightBroken"));
        final EmittedClass foreign = DefineFixtures.increment(ClassDesc.of("other.PreflightForeign"));

        assertThatIllegalArgumentException().isThrownBy(
                        () -> ClassDefiner.hidden(anchor).defineAll(List.of(broken, foreign)))
                .withMessageContaining("other.PreflightForeign");
    }

    @Test
    @DisplayName("a hidden batch reports the later definition failure with its emitted class name")
    void reportsMidBatchHiddenDefinitionFailure() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final EmittedClass valid = DefineFixtures.increment(ClassDesc.of(anchor.packageName(), "MidBatchA"));
        final EmittedClass broken = DefineFixtures.brokenReturn(ClassDesc.of(anchor.packageName(), "MidBatchB"));

        assertThatThrownBy(() -> ClassDefiner.hidden(anchor).defineAll(List.of(valid, broken)))
                .isInstanceOfSatisfying(ClassDefinitionException.class, exception -> assertAll(
                        () -> assertThat(exception.className()).isEqualTo(broken.name()),
                        () -> assertThat(exception.getCause()).isInstanceOf(VerifyError.class)));
    }

    @Test
    @DisplayName("an empty hidden batch retains the anchor loader")
    void definesEmptyHiddenBatch() {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final DefinedBatch batch = ClassDefiner.hidden(anchor).defineAll(List.of());

        assertAll(
                () -> assertThat(batch.classes()).isEmpty(),
                () -> assertThat(batch.loader()).isSameAs(anchor.anchorClass().getClassLoader()));
    }

    /**
     * Invokes one exactly typed int-returning handle for throwable assertions.
     *
     * @param handle the {@code ()int} handle
     * @return the handle result
     * @throws Throwable if generated execution fails
     */
    private static int invokeInt(@NotNull final MethodHandle handle) throws Throwable {
        return (int) handle.invokeExact();
    }

    /**
     * Creates a list with a null element without {@link List#of(Object)} rejecting it first.
     *
     * @return a mutable one-element list containing {@code null}
     */
    @NotNull
    private static List<EmittedClass> listWithNull() {
        final List<EmittedClass> values = new java.util.ArrayList<>();
        values.add(null);
        return values;
    }
}
