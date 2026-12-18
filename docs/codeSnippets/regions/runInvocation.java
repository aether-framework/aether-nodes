final StringBuilder standardOut = new StringBuilder();
final StringBuilder standardError = new StringBuilder();
final DriverInvocation invocation = DriverInvocation.builder(List.of("--version"))
        .workingDirectory(projectDirectory)
        .stdout(standardOut)
        .stderr(standardError)
        .iceReportDirectory(projectDirectory.resolve("ice"))
        .build();
final DriverResult result = driver.run(invocation);
