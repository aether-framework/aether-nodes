final List<ProbeCandidate> candidates = ToolchainProbe.system()
        .withConfigured(ToolKind.GCC, executable)
        .report(ToolKind.GCC);
return candidates.stream()
        .map(candidate -> candidate.source() + ": " + candidate.reason())
        .toList();
