final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("failure.g", "fail\n"));
final LineMapper lines = LineMapper.synthetic();
final ClassDesc name = ClassDesc.of("example.trace.MappedFailure");
final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
final EmittedClass emitted = JvmEmitter.defaults().emit(name, lines, classBuilder -> classBuilder
        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
        .withMethodBody("run", MethodTypeDesc.of(ConstantDescs.CD_void),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    lines.mark(code, unit.span(0, 4));
                    code.new_(exception).dup().invokespecial(
                            exception, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void)).athrow();
                })).emittedOrThrow();
final DefinedClass defined = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
        .define(emitted, null);
final GuestTraceTranslator translator = GuestTraceTranslator.create();
translator.register(defined);
try {
    defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void)).invokeExact();
    return "no failure\n";
} catch (final Throwable failure) {
    final MappedFrame frame = translator.translate(failure).getFirst();
    return "class: " + frame.className() + "\n"
            + "method: " + frame.methodName() + "\n"
            + "JVM line: " + frame.jvmLine() + "\n"
            + "span: " + frame.span() + "\n"
            + "hidden: " + frame.hidden() + "\n";
}
