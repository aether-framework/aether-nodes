final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final List<CfgProblem> problems = CfgVerifier.verify(cfg);
return problems.getFirst().kind().name();
