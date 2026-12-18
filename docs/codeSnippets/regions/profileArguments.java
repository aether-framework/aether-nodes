final List<String> arguments = new ArrayList<>(
        CSafetyProfile.debug().withDialect(CDialect.C17).arguments(compiler));
arguments.addAll(List.of("-c", source.toString(), "-o", object.toString()));
return Invocation.builder(compiler)
        .arguments(arguments)
        .input(source)
        .output(object)
        .generatedCode(true)
        .build();
