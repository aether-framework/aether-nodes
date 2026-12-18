final String explanation = Objects.requireNonNull(
        SourceCodes.CANNOT_READ.space().explanation(SourceCodes.CANNOT_READ));
return explanation.lines().findFirst().orElseThrow();
