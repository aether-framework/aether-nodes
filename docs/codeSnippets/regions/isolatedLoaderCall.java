final ClassDesc callerName = ClassDesc.of("example.calls.Caller");
final ClassDesc valuesName = ClassDesc.of("example.calls.Values");
final MethodTypeDesc type = MethodTypeDesc.of(ConstantDescs.CD_int);
final EmittedClass values = JvmEmitter.defaults().emit(valuesName, classBuilder -> classBuilder
        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
        .withMethodBody("value", type, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.bipush(9).ireturn())).emittedOrThrow();
final EmittedClass caller = JvmEmitter.defaults().emit(callerName, classBuilder -> classBuilder
        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
        .withMethodBody("call", type, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.invokestatic(valuesName, "value", type).ireturn())).emittedOrThrow();
final DefinedBatch batch = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
        .defineAll(List.of(caller, values));
return (int) batch.get(callerName).findStatic("call", type).invokeExact();
