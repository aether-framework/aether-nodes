final MergePolicy policy = MergePolicy.defaults()
        .with(ConfigPath.of("plugins"), MergeStrategy.accumulate())
        .with(ConfigPath.of("security"), MergeStrategy.unify());
// policy.strategyFor(ConfigPath.of("plugins", "enabled")) -> accumulate
// policy.strategyFor(ConfigPath.of("server", "port"))    -> lastWins
