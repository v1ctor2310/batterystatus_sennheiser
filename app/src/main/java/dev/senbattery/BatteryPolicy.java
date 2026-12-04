package dev.senbattery;

/** Per-component warning state. A missing reading leaves the previous warning latch alone. */
public final class BatteryPolicy {
    public static final int DEFAULT_THRESHOLD = 30;
    public static final int LEFT = 1;
    public static final int RIGHT = 2;
    public static final int CASE = 4;
    private static final int ALL = LEFT | RIGHT | CASE;

    private BatteryPolicy() {}

    public static boolean isValidLevel(int level) {
        return level >= 0 && level <= 100;
    }

    public static Decision evaluate(int threshold, int alertedMask, int left, int right, int caseLevel) {
        if (threshold < 1 || threshold > 100) {
            threshold = DEFAULT_THRESHOLD;
        }
        int[] levels = {left, right, caseLevel};
        int retained = alertedMask & ALL;
        int low = 0;
        for (int i = 0; i < levels.length; i++) {
            if (!isValidLevel(levels[i])) {
                continue;
            }
            int component = 1 << i;
            if (levels[i] < threshold) {
                low |= component;
            } else {
                retained &= ~component;
            }
        }
        return new Decision(retained, low & ~retained, low);
    }

    public static final class Decision {
        /** Previously notified bits still latched after processing recoveries. */
        public final int recoveredMask;
        /** Pending warnings. Add these to recoveredMask only after posting the notification. */
        public final int newLowMask;
        /** Parts currently measured below threshold, including parts already reported. */
        public final int lowMask;

        private Decision(int recoveredMask, int newLowMask, int lowMask) {
            this.recoveredMask = recoveredMask;
            this.newLowMask = newLowMask;
            this.lowMask = lowMask;
        }
    }
}
