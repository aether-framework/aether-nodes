final LineMapper lines = LineMapper.synthetic();
final ClassDesc byteBuffer = ClassDesc.of(ByteBuffer.class.getName());
final MethodTypeDesc type = MethodTypeDesc.of(
        ConstantDescs.CD_long.arrayType(), byteBuffer, ConstantDescs.CD_int);
final EmittedClass emitted = JvmEmitter.defaults().emit(
        name,
        lines,
        classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "read",
                        type,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                            code.loadConstant(plan.size()).newarray(TypeKind.LONG).astore(2);
                            for (int index = 0; index < plan.size(); index++) {
                                final Leaf leaf = plan.get(index);
                                lines.mark(code, leaf.span());
                                code.aload(2).loadConstant(index);
                                emitRead(code, byteBuffer, leaf);
                                code.lastore();
                            }
                            code.aload(2).areturn();
                        }))
        .emittedOrThrow();
