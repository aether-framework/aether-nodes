final int[] nextLocal = {cfg.valueCapacity()};
final LocalAllocator allocator = () -> new ValueId(nextLocal[0]++);
final StructuredFunction function = Structurer.structure(cfg, allocator, options);
