final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
final WasmModuleBuilder builder = WasmModuleBuilder.create();
builder.function("f", FuncType.empty(), code -> {
    code.mark(unit.span(0, 1));
    code.nop();
    code.mark(unit.span(3, 4));
    code.nop();
});
final WasmBinary binary = builder.build();
return binary.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults());
