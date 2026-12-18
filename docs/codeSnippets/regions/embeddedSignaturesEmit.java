final int flags = ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT
        | (handler.isVarargs() ? ClassFile.ACC_VARARGS : 0);
classBuilder.withMethod(handler.name(), handler.methodTypeDesc(), flags, methodBuilder -> {
            if (handler.signatureAttribute() != null) {
                methodBuilder.with(SignatureAttribute.of(handler.methodSignature()));
            }
            if (!handler.exceptionTypes().isEmpty()) {
                methodBuilder.with(ExceptionsAttribute.ofSymbols(handler.exceptionTypes()));
            }
            final List<MethodParameterInfo> parameters = handler.parameterNames().stream()
                    .map((@Nullable final String name) -> MethodParameterInfo.ofParameter(
                            Optional.ofNullable(name), 0))
                    .toList();
            methodBuilder.with(MethodParametersAttribute.of(parameters));
        });
