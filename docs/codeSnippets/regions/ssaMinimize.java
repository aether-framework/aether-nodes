final int removed = SsaMinimizer.minimize(cfg);
return removed + ":" + cfg.hasAliases();
