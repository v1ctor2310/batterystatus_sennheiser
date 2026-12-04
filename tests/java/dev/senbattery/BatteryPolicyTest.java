package dev.senbattery;

import static dev.senbattery.BatteryPolicy.*;

public final class BatteryPolicyTest {
    private static int checks;

    public static void main(String[] args) {
        check("boundary and missing case", 30, 0, 29, 30, -1, 0, LEFT, LEFT);
        check("zero is empty", 30, 0, 100, 50, 0, 0, CASE, CASE);
        check("all three low", 30, 0, 2, 1, 0, 0, LEFT | RIGHT | CASE, LEFT | RIGHT | CASE);
        check("unknown and invalid excluded", 30, 0, -1, 101, 255, 0, 0, 0);
        check("repeated warning suppressed", 30, LEFT, 10, 80, 70, LEFT, 0, LEFT);
        check("missing data retains latches", 30, LEFT | CASE, -1, -1, -1, LEFT | CASE, 0, 0);
        check("reconnect while still low", 30, LEFT | CASE, 15, 80, 10, LEFT | CASE, 0, LEFT | CASE);
        check("new part joins old warning", 30, LEFT, 15, 20, -1, LEFT, RIGHT, LEFT | RIGHT);
        check("independent recoveries", 30, LEFT | RIGHT | CASE, 30, 10, -1, RIGHT | CASE, 0, RIGHT);
        check("recovered part warns on next drop", 30, RIGHT | CASE, 29, 15, 25, RIGHT | CASE, LEFT, LEFT | RIGHT | CASE);
        check("lowered threshold clears recovered latch", 10, RIGHT, -1, 12, 10, 0, 0, 0);
        check("raised threshold selects new part", 50, CASE, 40, 50, 20, CASE, LEFT, LEFT | CASE);
        check("minimum threshold", 1, 0, -1, 1, 0, 0, CASE, CASE);
        check("maximum threshold", 100, 0, 99, 100, -1, 0, LEFT, LEFT);
        check("invalid threshold uses default", -5, 0, 29, 30, 31, 0, LEFT, LEFT);
        check("above-range threshold uses default", 101, 0, 29, 30, 31, 0, LEFT, LEFT);
        check("unrecognized state bits ignored", 30, 128 | RIGHT, 12, 30, -1, 0, LEFT, LEFT);
        check("invalid reading cannot clear a latch", 30, CASE, 100, 100, 255, CASE, 0, 0);
        Decision blocked = evaluate(30, LEFT, 35, 10, -1);
        check("notification can retry after permission granted", 30, blocked.recoveredMask,
              35, 10, -1, 0, RIGHT, RIGHT);
        check("threshold 1 ignores 1% earbuds and warns 0% case", 1, 0, 1, 1, 0, 0, CASE, CASE);
        check("all three recover simultaneously", 30, LEFT | RIGHT | CASE, 30, 30, 30, 0, 0, 0);
        check("all three missing keeps all latches and low mask 0", 30, LEFT | RIGHT | CASE, -1, -1, -1,
                LEFT | RIGHT | CASE, 0, 0);
        System.out.println(checks + " battery policy checks passed");
    }

    private static void check(String name, int threshold, int alerted, int left, int right,
                              int caseLevel, int retained, int newLow, int low) {
        Decision result = evaluate(threshold, alerted, left, right, caseLevel);
        if (result.recoveredMask != retained || result.newLowMask != newLow || result.lowMask != low) {
            throw new AssertionError(name + ": expected retained/new/low = " + retained + "/" + newLow + "/" + low
                    + ", got " + result.recoveredMask + "/" + result.newLowMask + "/" + result.lowMask);
        }
        checks++;
    }
}
