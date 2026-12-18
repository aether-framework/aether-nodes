final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
cfg.append(cfg.entry(), new DemoInst.Return(value));
final ValueId[] next = {new ValueId(cfg.valueCapacity())};
final StructuredFunction function = Structurer.structure(
        cfg,
        () -> next[0] = new ValueId(next[0].index() + 1));
return Traversal.over(StructuredFunction.shape()).size(function.root());
