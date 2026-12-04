package dev.senbattery;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ProtocolException;

/** The read-only Battery_GetBatteryLevels command in Sennheiser's GAIA v3 MTW3 profile. */
final class GaiaBattery {
    static final int UNKNOWN = -1;
    private static final int SENNHEISER_VENDOR = 0x0495;
    private static final int MAX_FRAME_PAYLOAD = 4096;
    private static final int MAX_GARBAGE_BYTES = 4096;
    private static final int MAX_FRAME_ATTEMPTS = 256;

    private GaiaBattery() {}

    static int[] query(InputStream source, OutputStream sink) throws IOException {
        sink.write(new byte[] {(byte) 0xff, 3, 0, 0, 4, (byte) 0x95, 6, 3});
        sink.flush();
        BufferedInputStream buffered = new BufferedInputStream(source, 8192);
        DataInputStream data = new DataInputStream(buffered);
        int garbage = 0;
        int validFrames = 0;

        // Resynchronize on 0xFF if stream begins with stray bytes or corrupted frames.
        for (int attempt = 0; attempt < MAX_FRAME_ATTEMPTS && validFrames < 64; attempt++) {
            int marker;
            while (true) {
                marker = buffered.read();
                if (marker < 0) {
                    throw new EOFException("End of GAIA stream");
                }
                if (marker == 0xff) break;
                if (++garbage > MAX_GARBAGE_BYTES) {
                    throw new ProtocolException("No GAIA frame marker");
                }
            }

            buffered.mark(8192);
            int version = data.readUnsignedByte();
            int flags = data.readUnsignedByte();
            boolean longLength = (flags & 2) != 0;
            if ((version != 1 && version != 3 && version != 4)
                    || (flags & ~3) != 0
                    || (longLength && version != 4)) {
                buffered.reset();
                continue;
            }
            int size = longLength ? data.readUnsignedShort() : data.readUnsignedByte();
            if (size > MAX_FRAME_PAYLOAD) {
                buffered.reset();
                continue;
            }
            int vendor = data.readUnsignedShort();
            int command = data.readUnsignedShort();
            byte[] payload = new byte[size];
            data.readFully(payload);
            if ((flags & 1) != 0) {
                int bodyXor = (vendor >> 8) ^ (vendor & 255) ^ (command >> 8) ^ (command & 255);
                for (byte value : payload) bodyXor ^= value & 255;
                int frameXor = bodyXor ^ 255 ^ version ^ flags ^ (size & 255) ^ (size >> 8);
                int checksum = data.readUnsignedByte();
                if (checksum != frameXor && checksum != bodyXor) {
                    buffered.reset();
                    continue;
                }
            }
            validFrames++;
            if (vendor != SENNHEISER_VENDOR) continue;
            if (command == 0x0783) throw new ProtocolException("Battery command rejected");
            if (command != 0x0703 && command != 0x0683) continue;
            // One byte is an aggregate reading and cannot be assigned to a component.
            if (size < 2 || size > 3) throw new ProtocolException("Unknown battery layout");
            int left = level(payload[0], true);
            int right = level(payload[1], true);
            int chargingCase = size == 3 ? level(payload[2], false) : UNKNOWN;
            return new int[] {left, right, chargingCase};
        }
        throw new ProtocolException("No battery response");
    }

    private static int level(byte raw, boolean earbud) {
        int value = raw & 255;
        // MTW3 reports 0 or 255 for an unavailable bud. Case 0 is a valid reading.
        return value > 100 || (earbud && value == 0) ? UNKNOWN : value;
    }
}
