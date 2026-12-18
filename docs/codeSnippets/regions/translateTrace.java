final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
final Span marked = unit.span(0, 4);
final LineMapper lines = LineMapper.synthetic();
final ClassDesc name = ClassDesc.of("example.trace.Throwing");
final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
final EmittedClass emitted = JvmEmitter.defaults().emit(
        name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, marked);
                            code.new_(exception).dup().ldc("generated boom").invokespecial(
                                    exception, "<init>", MethodTypeDesc.of(
                                            ConstantDescs.CD_void, ConstantDescs.CD_String)).athrow();
                        })).emittedOrThrow();
final DefinedClass defined = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
        .define(emitted, null);
final GuestTraceTranslator translator = GuestTraceTranslator.create();
translator.register(defined);
try {
    defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void)).invokeExact();
    return false;
} catch (final Throwable failure) {
    final List<MappedFrame> frames = translator.translate(failure);
    return !frames.isEmpty() && marked.equals(frames.getFirst().span());
}
