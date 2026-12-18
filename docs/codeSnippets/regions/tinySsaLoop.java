public static Cfg<Inst> buildLoop() {
    final Cfg<Inst> cfg = Cfg.create(INSTRUCTIONS);
    final SsaBuilder<String, Inst> ssa = SsaBuilder.create(cfg, undefinedHook());
    final BlockId header = cfg.addBlock();
    final BlockId body = cfg.addBlock();
    final BlockId exit = cfg.addBlock();
    final ValueId limit = cfg.result(cfg.append(cfg.entry(), new Const(10L)));
    final ValueId initial = cfg.result(cfg.append(cfg.entry(), new Const(0L)));
    ssa.define("counter", cfg.entry(), initial);
    cfg.append(cfg.entry(), new Jump(new BlockCall(header, List.of())));
    ssa.seal(cfg.entry());

    final ValueId counter = ssa.use("counter", header);
    final ValueId condition = cfg.result(cfg.append(header, new Less(counter, limit)));
    cfg.append(header, new Branch(
            condition,
            new BlockCall(body, List.of()),
            new BlockCall(exit, List.of())));

    ssa.seal(body);
    final ValueId one = cfg.result(cfg.append(body, new Const(1L)));
    final ValueId next = cfg.result(cfg.append(body, new Add(counter, one)));
    ssa.define("counter", body, next);
    cfg.append(body, new Jump(new BlockCall(header, List.of())));
    ssa.seal(header);
    ssa.seal(exit);
    cfg.append(exit, new Return(ssa.use("counter", exit)));
    ssa.finish();
    return cfg;
}
