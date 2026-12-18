final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final BlockId exit = cfg.addBlock();
final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
cfg.append(cfg.entry(), new DemoInst.Branch(
        condition,
        new BlockCall(exit, List.of()),
        new BlockCall(exit, List.of())));
cfg.append(exit, new DemoInst.Return(condition));
final ValueId[] next = {new ValueId(cfg.valueCapacity())};
final StructuredFunction result = Structurer.structure(
        cfg,
        () -> next[0] = new ValueId(next[0].index() + 1));
return result.labelCount();
