package dev.senbattery;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Renders a Samsung One UI-style circular battery ring bitmap with rounded progress caps. */
final class BatteryRingBitmap {
    private BatteryRingBitmap() {}

    static Bitmap create(Context context, int level, int sizeDp, int fgColor, int trackColor,
                         float trackScale, float progressScale) {
        int sizePx = Math.max(48, Math.round(sizeDp * context.getResources().getDisplayMetrics().density));
        Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        float stroke = sizePx * progressScale;
        float trackStroke = sizePx * trackScale;
        float pad = Math.max(stroke, trackStroke) * 0.6f;
        RectF bounds = new RectF(pad, pad, sizePx - pad, sizePx - pad);

        Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(trackStroke);
        trackPaint.setColor(trackColor);
        canvas.drawOval(bounds, trackPaint);

        if (level >= 0 && level <= 100) {
            Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setColor(fgColor);
            float sweep = level == 0 ? 1f : (360f * level / 100f);
            canvas.drawArc(bounds, -90f, sweep, false, arcPaint);
        }
        return bitmap;
    }
}
