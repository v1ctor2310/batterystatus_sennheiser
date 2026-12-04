package dev.senbattery;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Wire-format regression tests; run with scripts/test-gaia.sh, without a radio. */
public final class GaiaBatteryTest {
    private static int passed;

    private static byte[] hex(String value) {
        String[] parts = value.split(" ");
        byte[] bytes = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) bytes[i] = (byte) Integer.parseInt(parts[i], 16);
        return bytes;
    }

    private static int[] readBytes(byte[] response) throws IOException {
        InputStream source = new ByteArrayInputStream(response) {
            @Override public synchronized int read(byte[] buffer, int off, int len) {
                return super.read(buffer, off, Math.min(1, len)); // fragmented RFCOMM
            }
        };
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        int[] values = GaiaBattery.query(source, sink);
        if (!Arrays.equals(sink.toByteArray(), hex("ff 03 00 00 04 95 06 03"))) {
            throw new AssertionError("Incorrect battery query");
        }
        return values;
    }

    private static int[] read(String response) throws IOException {
        return readBytes(hex(response));
    }

    private static void levels(String response, int... expected) throws IOException {
        int[] actual = read(response);
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError(response + ": " + Arrays.toString(actual));
        }
        passed++;
    }

    private static void invalid(String response) throws IOException {
        invalidBytes(hex(response), response);
    }

    private static void invalidBytes(byte[] response, String label) throws IOException {
        try {
            readBytes(response);
        } catch (IOException expected) {
            passed++;
            return;
        }
        throw new AssertionError("Accepted invalid response: " + label);
    }

    public static void main(String[] args) throws Exception {
        levels("ff 03 00 03 04 95 07 03 1d 1e 1f", 29, 30, 31);
        levels("ff 04 00 03 04 95 06 83 50 ff 3c", 80, -1, 60);
        levels("ff 03 00 03 04 95 07 03 ff 50 ff", -1, 80, -1);
        levels("ff 03 00 02 04 95 07 03 64 64", 100, 100, -1);
        levels("ff 03 00 03 04 95 07 03 00 00 00", -1, -1, 0);
        levels("ff 03 00 03 04 95 07 03 65 fe 7f", -1, -1, -1);
        levels("ff 04 02 00 03 04 95 07 03 01 01 01", 1, 1, 1);
        levels("ff 01 00 03 04 95 07 03 1e 28 32", 30, 40, 50);
        levels("ff 03 01 03 04 95 07 03 50 50 3c 57", 80, 80, 60);
        levels("ff 03 00 03 00 1d 07 03 0a 0b 0c ff 03 00 01 04 95 07 02 01 "
                + "ff 03 00 03 04 95 07 03 50 4f 3c", 80, 79, 60);
        // Resynchronize after stray bytes, bogus 0xFF markers, and corrupted checksum frames.
        levels("00 12 ff 07 34 ff ff 03 00 03 04 95 07 03 50 4f 3c", 80, 79, 60);
        levels("ff 03 01 03 04 95 07 03 50 50 3c 00 ff 03 00 03 04 95 07 03 50 4f 3c", 80, 79, 60);
        invalid("ff 03 00 03 04 95 07 03 50 50"); // disconnected mid-frame
        invalid("ff 03 00 01 04 95 07 03 64"); // aggregate only
        invalid("ff 03 00 00 04 95 07 03");
        invalid("ff 03 00 01 04 95 07 83 05"); // explicit device rejection
        invalid("ff 03 01 03 04 95 07 03 50 50 3c 00"); // broken checksum
        invalid("ff 04 02 ff ff"); // oversized extended frame
        invalid("ff 03 02 00 03 04 95 07 03 01 01 01"); // long length invalid on v3
        invalid("ff 03 08 03 04 95 07 03 01 01 01"); // reserved flags
        invalid("ff 03 00 04 04 95 07 03 01 01 01 01"); // unexpected fields
        byte[] flood = new byte[5000];
        Arrays.fill(flood, (byte) 0x42);
        invalidBytes(flood, "garbage flood");
        System.out.println("Passed " + passed + " GAIA battery protocol cases.");
    }
}
