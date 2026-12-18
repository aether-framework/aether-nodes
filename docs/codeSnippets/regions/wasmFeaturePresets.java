final WasmFeatures features = WasmFeatures.wasm2().with(WasmFeature.TAIL_CALL).without(WasmFeature.SIMD);
return features.has(WasmFeature.TAIL_CALL) + " " + features.has(WasmFeature.SIMD)
        + " " + features.asSet().size();
