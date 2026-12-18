package generated.packets;

public final class HandshakePackets {
    private HandshakePackets() {
    }

    public record Position(int x, int y, int z) {
        public static final int FIXED_SIZE = 12;

        public void write(final java.nio.ByteBuffer out) {
            out.putInt(this.x);
            out.putInt(this.y);
            out.putInt(this.z);
        }

        public static Position read(final java.nio.ByteBuffer in) {
            return new Position(
                    in.getInt(),
                    in.getInt(),
                    in.getInt());
        }
    }

    public record Handshake(int protocol, int port, Position spawn) {
        public static final int ID = 0;
        public static final int FIXED_SIZE = 18;

        public void write(final java.nio.ByteBuffer out) {
            out.putInt(this.protocol);
            out.putShort((short) this.port);
            this.spawn.write(out);
        }

        public static Handshake read(final java.nio.ByteBuffer in) {
            return new Handshake(
                    in.getInt(),
                    in.getShort() & 0xFFFF,
                    HandshakePackets.Position.read(in));
        }
    }
}
