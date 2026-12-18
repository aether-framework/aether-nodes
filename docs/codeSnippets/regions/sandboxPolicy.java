final ResourcePolicy policy = ResourcePolicy.builder()
        .allowRoot(root)
        .symlinks(SymlinkPolicy.NEVER_FOLLOW)
        .allowListing(true)
        .maxListingEntries(64)
        .allowEnvironment(Set.of("HOME"))
        .build();
return ResourceResolvers.fileSystem(policy);
