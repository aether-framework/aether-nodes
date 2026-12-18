cfg.alias(oldValue, replacement);
final ValueId resolved = cfg.resolve(oldValue);
cfg.compactAliases();
return resolved + ":" + cfg.hasAliases();
