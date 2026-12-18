final DefinerAnchor anchor = DefinerAnchor.framework();
final EmittedClass emitted = JvmEmitter.defaults().emit(
        ClassDesc.of(anchor.packageName(), "Answer"), classBuilder -> classBuilder.withMethodBody(
                "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.lload(0).lconst_1().ladd().lreturn())).emittedOrThrow();
final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
return (long) defined.findStatic(
        "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long)).invokeExact(41L);
