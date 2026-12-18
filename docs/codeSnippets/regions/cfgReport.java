final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
final Diagnostics diagnostics = Diagnostics.create();
final int count = CfgVerifier.report(cfg, "demo", diagnostics);
diagnostics.finish();
return count;
