static void emitSizesClass(@NotNull final UnitContext<Void> context, @NotNull final String binaryName,
                           @NotNull final Resolved resolved) {
    final LineMapper lines = LineMapper.direct(context.sources(), context.source().id());
    final JvmEmitResult result = JvmEmitter.defaults().emit(
            ClassDesc.of(binaryName),
            lines,
            classBuilder -> {
                classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL);
                for (final Layout layout : resolved.layouts()) {
                    classBuilder.withMethodBody(
                            "sizeOf" + JavaNames.identifier(layout.name().text()),
                            MethodTypeDesc.of(ConstantDescs.CD_int),
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                            code -> {
                                lines.mark(code, layout.nameSpan());
                                code.loadConstant(resolved.sizes().get(layout)).ireturn();
                            });
                }
            });
    switch (result) {
        case JvmEmitResult.Emitted(final EmittedClass emitted) -> {
            final OutputPath path = OutputPath.of(emitted.classFilePath());
            context.outputs().write(path, emitted.bytes());
            context.artifact(path, OutputKind.CLASS);
        }
        case JvmEmitResult.Failed failed -> failed.diagnostics().forEach(context.diagnostics()::emit);
    }
}
