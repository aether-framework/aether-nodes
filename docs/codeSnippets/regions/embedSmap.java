final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "value"));
final LineMapper lines = LineMapper.synthetic();
final EmittedClass emitted = JvmEmitter.defaults().emit(
        ClassDesc.of("example.Generated"), lines, classBuilder -> classBuilder.withMethodBody(
                "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    lines.mark(code, unit.span());
                    code.return_();
                })).emittedOrThrow();
final EmittedClass debug = JvmSmap.embed(emitted, sources, SmapOptions.defaults());
return ClassFile.of().parse(debug.bytes()).findAttribute(Attributes.sourceDebugExtension()).isPresent();
