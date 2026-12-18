final WasmModuleBuilder module = WasmModuleBuilder.create();
final DeferredFunction run = module.deferredFunction("run", FuncType.empty());
module.exportFunction("run", run.handle());
run.encode(code -> {
    code.newLocal(NumType.I32, "counter");
    code.mark(Span.of(0, 4, 9));
});
final WasmBinary binary = module.build();
final FunctionLayout layout = binary.functions().getFirst();
return binary.size() + " " + layout.bodyStart() + ".." + layout.bodyEnd() + " " + binary.spanAt(34);
