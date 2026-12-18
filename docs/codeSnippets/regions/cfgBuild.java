final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final BlockId exit = cfg.addBlock();
final ValueId exitValue = cfg.addParameter(exit);
final ValueId literal = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(exit, List.of(literal))));
cfg.append(exit, new DemoInst.Return(exitValue));
return cfg.blocks().size() + cfg.predecessors(exit).size();
