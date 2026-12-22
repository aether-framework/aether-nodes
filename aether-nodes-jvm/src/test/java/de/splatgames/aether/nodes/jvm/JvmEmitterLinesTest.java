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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Label;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies emitter integration, read-back guards and diagnostic attribution for line mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterLinesTest {

    @Test
    @DisplayName("synthetic mapping writes SourceFile, line tables and one class-wide reverse map")
    void writesSourceFileAndLineTable() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "ab"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final LineMapper lines = LineMapper.synthetic();

        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Lines"), lines, classBuilder -> {
                    classBuilder.withMethodBody(
                            "one", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                lines.mark(code, first);
                                code.return_();
                            });
                    classBuilder.withMethodBody(
                            "two", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                lines.mark(code, second);
                                code.nop().nop();
                                lines.mark(code, first);
                                code.return_();
                            });
                }));
        final ClassModel model = ClassFile.of().parse(emitted.bytes());

        assertAll(
                () -> assertThat(model.findAttribute(Attributes.sourceFile()).orElseThrow()
                                .sourceFile().stringValue()).isEqualTo("<generated>"),
                () -> assertThat(lineNumbers(model, 0)).containsExactly("0:1"),
                () -> assertThat(lineNumbers(model, 1)).containsExactly("0:2", "2:1"),
                () -> assertThat(emitted.lineMap().entries()).containsExactly(
                        org.assertj.core.data.MapEntry.entry(1, first),
                        org.assertj.core.data.MapEntry.entry(2, second)));
    }

    @Test
    @DisplayName("a defined synthetic class reports its source name and synthetic line in a stack frame")
    void definedClassTraceShowsSyntheticLine() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final Span span = unit.span();
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Throwing"), lines, classBuilder -> classBuilder.withMethodBody(
                        "fail", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, span);
                            code.aconst_null().athrow();
                        })));
        final Class<?> defined = new TestLoader().define("p.Throwing", emitted.bytes());

        final NullPointerException failure = org.junit.jupiter.api.Assertions.assertThrows(
                NullPointerException.class, () -> {
                    final java.lang.invoke.MethodHandle handle = MethodHandles.publicLookup()
                            .findStatic(defined, "fail", MethodType.methodType(void.class));
                    handle.invokeExact();
                });
        final StackTraceElement frame = failure.getStackTrace()[0];

        assertAll(
                () -> assertThat(frame.getFileName()).isEqualTo("<generated>"),
                () -> assertThat(frame.getLineNumber()).isEqualTo(1));
    }

    @Test
    @DisplayName("direct mapping writes physical guest lines and line-content spans")
    void directMapsGuestLines() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("dir/guest.g", "a\nb"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());

        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Direct"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(2, 3));
                            code.return_();
                        })));

        assertAll(
                () -> assertThat(emitted.lineMap().sourceFileName()).isEqualTo("guest.g"),
                () -> assertThat(emitted.lineMap().spanOf(2)).isEqualTo(unit.span(2, 3)),
                () -> assertThat(lineNumbers(ClassFile.of().parse(emitted.bytes()), 0)).containsExactly("0:2"));
    }

    @Test
    @DisplayName("direct line 70000 fails as AN0724 without unsigned truncation")
    void directLineOutOfRange() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("big.g", "\n".repeat(69_999) + "x"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final Span span = unit.span(69_999, 70_000);

        final JvmEmitResult.Failed failed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.BigLines"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, span);
                            code.return_();
                        })), JvmEmitFailure.LINE_OUT_OF_RANGE);

        assertAll(
                () -> assertThat(failed.diagnostic().code().id()).isEqualTo("AN0724"),
                () -> assertThat(failed.diagnostic().message().toPlainString())
                        .isEqualTo("line 70000 of big.g exceeds the class-file line number limit of 65535"),
                () -> assertThat(failed.diagnostic().labels()).extracting(label -> label.span())
                        .containsExactly(span),
                () -> assertThat(failed.partialBytes()).isNull());
    }

    @Test
    @DisplayName("direct code from another unit fails as AN0725 with both source names")
    void directForeignUnit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.g", "x"));
        final SourceUnit other = sources.addRoot(SourceText.of("other.g", "y"));
        final LineMapper lines = LineMapper.direct(sources, root.id());

        final JvmEmitResult.Failed failed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Foreign"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, other.span());
                            code.return_();
                        })), JvmEmitFailure.FOREIGN_UNIT);

        assertAll(
                () -> assertThat(failed.diagnostic().message().toPlainString())
                        .isEqualTo("code from other.g cannot be line-mapped directly into a class bound to root.g"),
                () -> assertThat(failed.diagnostic().notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("use synthetic line mapping with LineMapper.synthetic()"));
    }

    @Test
    @DisplayName("an out-of-bounds direct span propagates from the emission body by identity")
    void propagatesOutOfBoundsDirectSpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("root.g", "x"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final Span outside = Span.of(unit.id(), 0, 2);
        final IllegalArgumentException[] observed = new IllegalArgumentException[1];

        assertThatThrownBy(() -> JvmEmitter.defaults().emit(
                ClassDesc.of("p.OutOfBounds"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            try {
                                lines.mark(code, outside);
                            } catch (final IllegalArgumentException exception) {
                                observed[0] = exception;
                                throw exception;
                            }
                        })))
                .isSameAs(observed[0])
                .hasMessage("span " + outside + " lies outside unit root.g");
    }

    @Test
    @DisplayName("synthetic mapping emits at 65535 spans and fails as a value at span 65536")
    void enforcesSyntheticSpanLimit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("many.g", "x".repeat(65_536)));
        final LineMapper atLimitLines = LineMapper.synthetic();
        final EmittedClass atLimit = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.AtLimit"), atLimitLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 65_535; index++) {
                                atLimitLines.mark(code, unit.span(index, index + 1));
                            }
                            code.return_();
                        })));
        final LineMapper overLines = LineMapper.synthetic();
        final Span overflow = unit.span(65_535, 65_536);
        final JvmEmitResult.Failed over = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.OverLimit"), overLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 65_535; index++) {
                                overLines.mark(code, unit.span(index, index + 1));
                            }
                            overLines.mark(code, overflow);
                            code.return_();
                        })), JvmEmitFailure.LINE_TABLE_OVERFLOW);

        assertAll(
                () -> assertThat(atLimit.lineMap().entries()).containsEntry(1, unit.span(0, 1)),
                () -> assertThat(atLimit.lineMap().size()).isEqualTo(65_535),
                () -> assertThat(atLimit.lineMap().spanOf(65_535)).isEqualTo(unit.span(65_534, 65_535)),
                () -> assertThat(over.partialBytes()).isNull(),
                () -> assertThat(over.diagnostic().labels()).extracting(label -> label.span())
                        .containsExactly(overflow));
    }

    @Test
    @DisplayName("a swallowed line abort still fails, while a later body exception wins by identity")
    void handlesSwallowedAbortAndBodyException() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("many.g", "x".repeat(65_536)));
        final LineMapper swallowedLines = LineMapper.synthetic();
        final JvmEmitResult.Failed swallowed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Swallowed"), swallowedLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            allocateOverflow(swallowedLines, unit, code);
                            code.return_();
                        })), JvmEmitFailure.LINE_TABLE_OVERFLOW);
        final LineMapper throwingLines = LineMapper.synthetic();
        final IllegalStateException bodyFailure = new IllegalStateException("body wins");

        assertAll(
                () -> assertThat(swallowed.failure()).isSameAs(JvmEmitFailure.LINE_TABLE_OVERFLOW),
                () -> assertThatThrownBy(() -> JvmEmitter.defaults().emit(
                                ClassDesc.of("p.BodyWins"), throwingLines,
                                classBuilder -> classBuilder.withMethodBody(
                                        "m", MethodTypeDesc.of(CD_void),
                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                            allocateOverflow(throwingLines, unit, code);
                                            throw bodyFailure;
                                        })))
                        .isSameAs(bodyFailure));
    }

    @Test
    @DisplayName("a user resolver failure precedes a swallowed line-mapping abort")
    void propagatesResolverFailureBeforeSwallowedLineAbort() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("many.g", "x".repeat(65_536)));
        final LineMapper lines = LineMapper.synthetic();
        final IllegalArgumentException resolverFailure = new IllegalArgumentException("resolver");
        final JvmEmitter emitter = JvmEmitter.builder()
                .classFileVersion(50)
                .resolver(type -> {
                    throw resolverFailure;
                })
                .build();
        final ClassDesc first = ClassDesc.of("gen.A");
        final ClassDesc second = ClassDesc.of("gen.B");

        assertThatThrownBy(() -> emitter.emit(
                        ClassDesc.of("p.ResolverBeforeLine"), lines,
                        classBuilder -> classBuilder.withMethodBody(
                                "choose", MethodTypeDesc.of(CD_Object, CD_boolean),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                    allocateOverflow(lines, unit, code);
                                    final Label useSecond = code.newLabel();
                                    final Label done = code.newLabel();
                                    code.iload(0).ifeq(useSecond);
                                    code.aconst_null().checkcast(first).goto_(done);
                                    code.labelBinding(useSecond).aconst_null().checkcast(second);
                                    code.labelBinding(done).areturn();
                                })))
                .isSameAs(resolverFailure);
    }

    @Test
    @DisplayName("a line-mapping failure precedes a writer code-size rejection after the body returns")
    void preservesLineFailureBeforeWriterCodeSizeRejection() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("many.g", "x".repeat(65_536)));
        final LineMapper lines = LineMapper.synthetic();

        final JvmEmitResult.Failed failed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.LineBeforeWriter"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            allocateOverflow(lines, unit, code);
                            for (int index = 0; index < 65_535; index++) {
                                code.nop();
                            }
                            code.return_();
                        })), JvmEmitFailure.LINE_TABLE_OVERFLOW);

        assertAll(
                () -> assertThat(failed.diagnostic().code().id()).isEqualTo("AN0723"),
                () -> assertThat(failed.partialBytes()).isNull());
    }

    @Test
    @DisplayName("a mapper cannot be reused after emission failure or a thrown body")
    void rejectsReuseOnEveryCompletionPath() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final LineMapper emittedLines = LineMapper.synthetic();
        requireEmitted(emitReturn("p.EmittedOnce", emittedLines, unit.span()));

        final SourceMap bigSources = SourceMap.create();
        final SourceUnit big = bigSources.addRoot(SourceText.of("big.g", "\n".repeat(65_535) + "x"));
        final LineMapper failedLines = LineMapper.direct(bigSources, big.id());
        requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.FailedOnce"), failedLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            failedLines.mark(code, big.span(65_535, 65_536));
                            code.return_();
                        })), JvmEmitFailure.LINE_OUT_OF_RANGE);

        final LineMapper thrownLines = LineMapper.synthetic();
        assertThatThrownBy(() -> JvmEmitter.defaults().emit(
                ClassDesc.of("p.ThrownOnce"), thrownLines, _ -> {
                    throw new IllegalStateException("stop");
                })).isInstanceOf(IllegalStateException.class);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> emitReturn("p.EmittedTwice", emittedLines, unit.span()))
                        .withMessageContaining("was already used for class p.EmittedOnce"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> emitReturn("p.FailedTwice", failedLines, big.span(0, 0)))
                        .withMessageContaining("was already used for class p.FailedOnce"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> emitReturn("p.ThrownTwice", thrownLines, unit.span()))
                        .withMessageContaining("was already used for class p.ThrownOnce"));
    }

    @Test
    @DisplayName("two concurrent emissions with one mapper admit exactly one")
    void concurrentReuseAdmitsOne() throws InterruptedException {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final LineMapper lines = LineMapper.synthetic();
        final CountDownLatch start = new CountDownLatch(1);
        final Object[] outcomes = new Object[2];
        final Thread first = Thread.ofPlatform().unstarted(
                emissionTask(start, outcomes, 0, "p.ConcurrentA", lines, unit.span()));
        final Thread second = Thread.ofPlatform().unstarted(
                emissionTask(start, outcomes, 1, "p.ConcurrentB", lines, unit.span()));
        first.start();
        second.start();
        start.countDown();
        first.join(60_000);
        second.join(60_000);

        assertAll(
                () -> assertThat(first.isAlive()).isFalse(),
                () -> assertThat(second.isAlive()).isFalse(),
                () -> assertThat(List.of(outcomes)).filteredOn(JvmEmitResult.Emitted.class::isInstance).hasSize(1),
                () -> assertThat(List.of(outcomes)).filteredOn(IllegalArgumentException.class::isInstance).hasSize(1));
    }

    @Test
    @DisplayName("nested foreign builders are rejected while nested blocks of the bound method are accepted")
    void enforcesBuilderOwnershipByConstantPool() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span();
        final LineMapper foreignLines = LineMapper.synthetic();

        assertThatThrownBy(() -> JvmEmitter.defaults().emit(
                        ClassDesc.of("p.Outer"), foreignLines, _ -> {
                            final JvmEmitResult nested = JvmEmitter.defaults().emit(
                                    ClassDesc.of("p.Inner"), classBuilder -> classBuilder.withMethodBody(
                                            "m", MethodTypeDesc.of(CD_void),
                                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                                foreignLines.mark(code, span);
                                                code.return_();
                                            }));
                            assertThat(nested).isNotNull();
                        }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("code belongs to another class than p.Outer");

        final LineMapper blockLines = LineMapper.synthetic();
        final EmittedClass block = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Block"), blockLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            code.block(nested -> {
                                blockLines.mark(nested, span);
                                nested.nop();
                            });
                            code.return_();
                        })));
        assertThat(block.lineMap().spanOf(1)).isEqualTo(span);
    }

    @Test
    @DisplayName("a trailing mapped line is rejected with partial bytes and its source label")
    void rejectsTrailingLineNumber() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span();
        final LineMapper lines = LineMapper.synthetic();

        final JvmEmitResult.Failed failed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Trailing"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            code.return_();
                            lines.mark(code, span);
                        })), JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString())
                        .contains("line number 1 of method m()void is recorded after the method's last instruction"),
                () -> assertThat(failed.diagnostic().labels()).extracting(label -> label.span())
                        .containsExactly(span));
    }

    @Test
    @DisplayName("a trailing mark matching the preceding line is deduplicated and remains valid")
    void acceptsDeduplicatedTrailingLineNumber() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span();
        final LineMapper lines = LineMapper.synthetic();

        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.DeduplicatedTrailing"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, span);
                            code.return_();
                            lines.mark(code, span);
                        })));

        assertAll(
                () -> assertThat(lineNumbers(ClassFile.of().parse(emitted.bytes()), 0)).containsExactly("0:1"),
                () -> assertThat(emitted.lineMap().spanOf(1)).isEqualTo(span));
    }

    @Test
    @DisplayName("a truncated 65536-entry line table fails while 65535 in-code entries emit")
    void enforcesLineTableEntryCount() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "ab"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final LineMapper fullLines = LineMapper.synthetic();
        final EmittedClass full = requireEmitted(emitAlternatingTable(
                "p.FullTable", fullLines, first, second, false));
        final LineMapper truncatedLines = LineMapper.synthetic();
        final JvmEmitResult.Failed truncated = requireFailure(emitAlternatingTable(
                "p.TruncatedTable", truncatedLines, first, second, true), JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(lineNumbers(ClassFile.of().parse(full.bytes()), 0)).hasSize(65_535),
                () -> assertThat(truncated.partialBytes()).isNotNull(),
                () -> assertThat(truncated.diagnostic().message().toPlainString())
                        .contains("line number table of method m()void has more than 65535 entries"));
    }

    @Test
    @DisplayName("the written body SourceFile overrides mapper metadata and None reports its own written value")
    void reportsBodySourceFileOverride() {
        final LineMapper synthetic = LineMapper.synthetic();
        final EmittedClass mapped = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Override"), synthetic, classBuilder -> {
                    classBuilder.with(SourceFileAttribute.of("Mine.g"));
                    classBuilder.withMethodBody(
                            "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                            code -> code.return_());
                }));
        final EmittedClass none = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.NoneSource"), LineMapper.none(), classBuilder ->
                        classBuilder.with(SourceFileAttribute.of("Mine.g"))));
        final EmittedClass empty = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.EmptySource"), LineMapper.none(), classBuilder ->
                        classBuilder.with(SourceFileAttribute.of(""))));
        final ClassModel emptyModel = ClassFile.of().parse(empty.bytes());

        assertAll(
                () -> assertThat(mapped.lineMap().sourceFileName()).isEqualTo("Mine.g"),
                () -> assertThat(none.lineMap().sourceFileName()).isEqualTo("Mine.g"),
                () -> assertThat(emptyModel.findAttribute(Attributes.sourceFile()).orElseThrow()
                                .sourceFile().stringValue()).isEmpty(),
                () -> assertThat(empty.lineMap().sourceFileName()).isNull());
    }

    @Test
    @DisplayName("a body line number without a synthetic allocation remains emitted and unattributed")
    void bodyLineNumberWithoutId() {
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.BodyLine"), LineMapper.synthetic(), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lineNumber(7).return_())));

        assertAll(
                () -> assertThat(lineNumbers(ClassFile.of().parse(emitted.bytes()), 0)).containsExactly("0:7"),
                () -> assertThat(emitted.lineMap().spanOf(7)).isNull());
    }

    @Test
    @DisplayName("method warnings carry the first mapped span and remain locationless without marks")
    void attributesMethodWarnings() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span();
        final JvmEmitter emitter = JvmEmitter.builder().methodSizeWarning(1).build();
        final LineMapper mappedLines = LineMapper.synthetic();
        final EmittedClass mapped = requireEmitted(emitter.emit(
                ClassDesc.of("p.MappedWarning"), mappedLines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            mappedLines.mark(code, span);
                            code.nop().return_();
                        })));
        final EmittedClass unmapped = requireEmitted(emitter.emit(
                ClassDesc.of("p.UnmappedWarning"), LineMapper.none(), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.nop().return_())));

        assertAll(
                () -> assertThat(mapped.warnings().getFirst().labels()).extracting(label -> label.span())
                        .containsExactly(span),
                () -> assertThat(unmapped.warnings().getFirst().labels()).isEmpty());
    }

    @Test
    @DisplayName("a frame failure carries the affected method's first mapped span")
    void frameProblemCarriesMethodSpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span();
        final LineMapper lines = LineMapper.synthetic();
        final JvmEmitResult.Failed failed = requireFailure(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Frame"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, span);
                            code.iconst_0().istore(65_535).return_();
                        })), JvmEmitFailure.FRAME_TOO_LARGE);

        assertThat(failed.diagnostic().labels()).extracting(label -> label.span()).containsExactly(span);
    }

    @Test
    @DisplayName("a line failure dumps only its problem file and removes a stale class file")
    void lineFailureDumpsProblemOnly(@TempDir @NotNull final Path temporary) throws IOException {
        final Path staleClass = temporary.resolve("p/Overflow.class");
        Files.createDirectories(staleClass.getParent());
        Files.write(staleClass, new byte[]{1});
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("many.g", "x".repeat(65_536)));
        final LineMapper lines = LineMapper.synthetic();
        final JvmEmitter emitter = JvmEmitter.builder().dumpFailuresTo(temporary).build();

        final JvmEmitResult.Failed failed = requireFailure(emitter.emit(
                ClassDesc.of("p.Overflow"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 65_536; index++) {
                                lines.mark(code, unit.span(index, index + 1));
                            }
                            code.return_();
                        })), JvmEmitFailure.LINE_TABLE_OVERFLOW);
        final String problem = Files.readString(
                temporary.resolve("p/Overflow.problem.txt"), StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNull(),
                () -> assertThat(problem).contains("failure: LINE_TABLE_OVERFLOW")
                        .contains("diagnostic: class `p.Overflow` maps more than 65535 distinct source positions"),
                () -> assertThat(staleClass).doesNotExist());
    }

    /**
     * Catches and swallows the first overflow abort after allocating all representable synthetic ids.
     *
     * @param lines mapper under test
     * @param unit unit supplying 65,536 distinct spans
     * @param code current method builder
     */
    private static void allocateOverflow(@NotNull final LineMapper lines, @NotNull final SourceUnit unit,
                                         @NotNull final java.lang.classfile.CodeBuilder code) {
        for (int index = 0; index < 65_535; index++) {
            lines.mark(code, unit.span(index, index + 1));
        }
        try {
            lines.mark(code, unit.span(65_535, 65_536));
        } catch (final RuntimeException ignored) {
            // The emitter must retain the sticky failure even when a body deliberately swallows its control exception.
        }
    }

    /**
     * Returns a task that waits for a bounded common start signal and records either result or failure.
     *
     * @param start common start latch
     * @param outcomes two-slot result array
     * @param index destination index
     * @param name unique binary class name
     * @param lines shared mapper under contention
     * @param span source span marked by the winning emission
     * @return an unstarted-thread task
     */
    @NotNull
    private static Runnable emissionTask(@NotNull final CountDownLatch start, @NotNull final Object[] outcomes,
                                         final int index, @NotNull final String name, @NotNull final LineMapper lines,
                                         @NotNull final Span span) {
        return () -> {
            try {
                if (!start.await(60, TimeUnit.SECONDS)) {
                    outcomes[index] = new AssertionError("start latch did not open within 2 seconds");
                    return;
                }
                outcomes[index] = emitReturn(name, lines, span);
            } catch (final Throwable failure) {
                outcomes[index] = failure;
            }
        };
    }

    /**
     * Emits one marked return method.
     *
     * @param name binary class name
     * @param lines mapper to pass and mark
     * @param span source span to mark
     * @return the emission result
     */
    @NotNull
    private static JvmEmitResult emitReturn(@NotNull final String name, @NotNull final LineMapper lines,
                                            @NotNull final Span span) {
        return JvmEmitter.defaults().emit(
                ClassDesc.of(name), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, span);
                            code.return_();
                        }));
    }

    /**
     * Builds a maximal method with alternating line numbers and an optional trailing 65,536th entry.
     *
     * @param name binary class name
     * @param lines synthetic mapper
     * @param first first alternating source span
     * @param second second alternating source span
     * @param trailing whether to append a line mark after the final instruction
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitAlternatingTable(@NotNull final String name,
            @NotNull final LineMapper lines,
            @NotNull final Span first,
            @NotNull final Span second,
            final boolean trailing) {
        return JvmEmitter.defaults().emit(
                ClassDesc.of(name), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 65_534; index++) {
                                lines.mark(code, (index & 1) == 0 ? first : second);
                                code.nop();
                            }
                            lines.mark(code, first);
                            code.return_();
                            if (trailing) {
                                lines.mark(code, second);
                            }
                        }));
    }

    /**
     * Extracts one method's line-number entries as literal program-counter and line pairs.
     *
     * @param model parsed class model
     * @param methodIndex method index in class-file order
     * @return line entries in attribute order
     */
    @NotNull
    private static List<String> lineNumbers(@NotNull final ClassModel model, final int methodIndex) {
        final CodeAttribute code = model.methods().get(methodIndex).findAttribute(Attributes.code()).orElseThrow();
        final LineNumberTableAttribute table = code.findAttribute(Attributes.lineNumberTable()).orElseThrow();
        return table.lineNumbers().stream()
                .map(line -> line.startPc() + ":" + line.lineNumber())
                .toList();
    }

    /**
     * Requires the successful result branch.
     *
     * @param result result under test
     * @return the emitted class
     */
    @NotNull
    private static EmittedClass requireEmitted(@NotNull final JvmEmitResult result) {
        assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class);
        return ((JvmEmitResult.Emitted) result).emitted();
    }

    /**
     * Requires one classified failure branch.
     *
     * @param result result under test
     * @param expected expected failure classification
     * @return the failed result
     */
    @NotNull
    private static JvmEmitResult.Failed requireFailure(@NotNull final JvmEmitResult result,
                                                       @NotNull final JvmEmitFailure expected) {
        assertThat(result).isInstanceOf(JvmEmitResult.Failed.class);
        final JvmEmitResult.Failed failed = (JvmEmitResult.Failed) result;
        assertThat(failed.failure()).isSameAs(expected);
        return failed;
    }

    /**
     * Defines emitted bytes without delegation to an existing class of the same name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestLoader extends ClassLoader {

        /**
         * Creates an isolated child loader.
         */
        private TestLoader() {
            super(null);
        }

        /**
         * Defines one complete class.
         *
         * @param name binary class name
         * @param bytes complete class-file bytes
         * @return the defined class
         */
        @NotNull
        private Class<?> define(@NotNull final String name, @NotNull final byte[] bytes) {
            return this.defineClass(name, bytes, 0, bytes.length);
        }
    }
}
