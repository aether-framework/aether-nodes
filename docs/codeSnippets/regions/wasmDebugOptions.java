final WasmModuleBuilder builder = WasmModuleBuilder.create();
builder.function("run", FuncType.empty(), code -> { });
builder.debug(DebugOptions.none()
        .withNames(true)
        .withModuleName("demo")
        .withProducer("language", "Tiny", "1.0")
        .withSourceMappingUrl("demo.wasm.map")
        .withBuildId(new BuildId.Content()));
final DecodedModule module = WasmReader.read(
        builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
final NameSection names = Objects.requireNonNull(module.names(), "names");
final Producers producers = Objects.requireNonNull(module.producers(), "producers");
final byte[] buildId = Objects.requireNonNull(module.buildId(), "buildId");
return names.moduleName() + " "
        + names.functionNames().find(0) + " "
        + module.sourceMappingUrl() + " "
        + producers.entries("language") + " "
        + buildId.length;
