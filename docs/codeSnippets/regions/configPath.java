final ConfigPath port = ConfigPath.of("server", "port");
final ConfigPath fileName = ConfigPath.of("logging", "file.name");
// port.toString()     -> server.port
// fileName.toString() -> logging."file.name"
// port.parent()       -> server
