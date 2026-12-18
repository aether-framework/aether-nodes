@NotNull
static WasmBinary emit(@NotNull final Lowered lowered, @Nullable final String sourceMappingUrl) {
    Objects.requireNonNull(lowered, "lowered");
    final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm2())
            .debug(DebugOptions.none().withNames(true).withSourceMappingUrl(sourceMappingUrl));
    final Map<Name, DeferredFunction> functions = new HashMap<>();
    for (final FunctionDecl function : lowered.functions()) {
        final FuncType type = FuncType.of(
                java.util.Collections.nCopies(function.parameters().size(), NumType.I64),
                List.of(NumType.I64));
        functions.put(function.name(), module.deferredFunction(function.name().text(), type));
    }
    for (final FunctionDecl function : lowered.functions()) {
        final DeferredFunction deferred = requireFunction(function.name(), functions);
        final Cfg<Inst> cfg = lowered.bodies().get(function.name());
        if (cfg == null) {
            throw new IllegalStateException("missing body for function " + function.name().text());
        }
        deferred.encode(code -> encodeBody(code, cfg, function.parameters().size(), functions));
        module.exportFunction(function.name().text(), deferred.handle());
    }
    return module.build();
}
