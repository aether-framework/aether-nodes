@NotNull
static final MergePolicy POLICY = MergePolicy.defaults().with(
        ConfigPath.of("server", "alias"), MergeStrategy.accumulate());
