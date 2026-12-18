final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.UNLIMITED)
        .build();
final String repeated = GuestText.repeat("ab", 3L, context);
return repeated + " " + context.allocationUnitsUsed();
