return String.join(
        "\n",
        WatLiterals.identifier("counter"),
        WatLiterals.identifier("a b"),
        WatLiterals.string(new byte[] {0, 'h', 'i', (byte) 0xFF}),
        WatLiterals.f32(Float.floatToRawIntBits(1.5f)),
        WatLiterals.f64(0x7FF8000000000001L));
