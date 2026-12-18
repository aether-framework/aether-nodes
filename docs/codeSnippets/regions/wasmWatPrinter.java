final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();
return WatPrinter.toString(module, WatOptions.defaults());
