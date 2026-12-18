final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final BlockId left = cfg.addBlock();
final BlockId right = cfg.addBlock();
final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
cfg.append(cfg.entry(), new DemoInst.Branch(
        condition,
        new BlockCall(left, List.of()),
        new BlockCall(right, List.of())));
cfg.append(left, new DemoInst.Jump(new BlockCall(right, List.of())));
cfg.append(right, new DemoInst.Jump(new BlockCall(left, List.of())));
final ValueId[] next = {new ValueId(cfg.valueCapacity())};
final StructuredFunction result = Structurer.structure(
        cfg,
        () -> next[0] = new ValueId(next[0].index() + 1),
        StructureOptions.defaults().withNodeSplitting(1));
return result.dispatchLocal() != null;
