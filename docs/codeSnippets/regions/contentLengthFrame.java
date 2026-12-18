final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
try (StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), buffer)) {
    transport.send("{\"x\":\"ä\"}".getBytes(StandardCharsets.UTF_8));
}
return buffer.toString(StandardCharsets.UTF_8).replace("\r\n", "\\r\\n");
