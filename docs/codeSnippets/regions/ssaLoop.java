final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final SsaBuilder<String, DemoInst> ssa = SsaBuilder.create(cfg, ZERO_HOOK);
final BlockId header = cfg.addBlock();
final BlockId body = cfg.addBlock();
final BlockId exit = cfg.addBlock();
final ValueId limit = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(10)));
final ValueId initial = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(0)));
ssa.define("counter", cfg.entry(), initial);
cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(header, List.of())));
ssa.seal(cfg.entry());
final ValueId counter = ssa.use("counter", header);
final ValueId condition = cfg.result(cfg.append(header, new DemoInst.Add(counter, limit)));
cfg.append(header, new DemoInst.Branch(
        condition,
        new BlockCall(body, List.of()),
        new BlockCall(exit, List.of())));
ssa.seal(body);
final ValueId one = cfg.result(cfg.append(body, new DemoInst.Literal(1)));
final ValueId next = cfg.result(cfg.append(body, new DemoInst.Add(counter, one)));
ssa.define("counter", body, next);
cfg.append(body, new DemoInst.Jump(new BlockCall(header, List.of())));
ssa.seal(header);
ssa.seal(exit);
cfg.append(exit, new DemoInst.Return(ssa.use("counter", exit)));
return ssa.finish().parametersCreated();
