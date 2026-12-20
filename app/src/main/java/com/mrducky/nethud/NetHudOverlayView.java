package com.mrducky.nethud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

public class NetHudOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private String current = "--";
    private String targetSummary = "";
    private double average;
    private double jitter;
    private double failedRate;
    private double down;
    private double up;
    private int wifi = -127;
    private int link = -1;
    private long[] history = new long[0];
    private String speedStatus = "RUN A SPEED TEST";

    public NetHudOverlayView(Context context) {
        super(context);
    }

    // Compatibility overload for the unused legacy service source file.
    public void setMetrics(String current, double average, double jitter,
                           double failedRate, double down, double up,
                           int wifi, int link, long[] history) {
        setMetrics(current, average, jitter, failedRate, down, up,
                wifi, link, history, "");
    }

    public void setMetrics(String current, double average, double jitter,
                           double failedRate, double down, double up,
                           int wifi, int link, long[] history,
                           String targetSummary) {
        this.current = current == null ? "--" : current;
        this.average = average;
        this.jitter = jitter;
        this.failedRate = failedRate;
        this.down = down;
        this.up = up;
        this.wifi = wifi;
        this.link = link;
        this.history = history == null ? new long[0] : history.clone();
        this.targetSummary = targetSummary == null ? "" : targetSummary;
        invalidate();
    }

    public void setSpeedTest(double downMbps, double upMbps, String status) {
        this.down = downMbps;
        this.up = upMbps;
        this.speedStatus = status == null ? "" : status;
        invalidate();
    }

    private void setPaint(int color, float textSize, Paint.Style style, boolean bold) {
        paint.setColor(color);
        paint.setTextSize(textSize);
        paint.setStyle(style);
        paint.setStrokeWidth(1.5f);
        paint.setTypeface(Typeface.create(
                "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    private void text(Canvas canvas, String value, float x, float y,
                      float size, int color, boolean bold) {
        setPaint(color, size, Paint.Style.FILL, bold);
        canvas.drawText(value, x, y, paint);
    }

    private void card(Canvas canvas, float left, float top, float right,
                      float bottom, int color, float radius) {
        rect.set(left, top, right, bottom);
        setPaint(color, 1f, Paint.Style.FILL, false);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        if (w < dp(200) || h < dp(180)) return;

        canvas.drawColor(0xFF0E1723);
        rect.set(0, 0, w, h);
        setPaint(0xFF111D2A, 1f, Paint.Style.FILL, false);
        canvas.drawRoundRect(rect, 22f * s, 22f * s, paint);

        float margin = 28f * s;
        text(canvas, "CURRENT INTERNET RTT", margin, h * 0.095f,
                13f * s, 0xFF91A7BE, true);

        int currentColor = current.equals("NO RESPONSE")
                ? 0xFFFF8D82 : 0xFFF4F7FB;
        text(canvas, current, margin, h * 0.255f,
                56f * s, currentColor, true);
        text(canvas, "Median TCP connection time to public endpoints — not game ping",
                margin + 4f * s, h * 0.305f, 11f * s,
                0xFF8FA3B9, false);

        text(canvas, targetSummary, margin + 4f * s, h * 0.365f,
                11f * s, 0xFFB8C9D9, true);

        float gap = 14f * s;
        float cardTop = h * 0.405f;
        float cardBottom = h * 0.555f;
        float cardWidth = (w - margin * 2f - gap * 2f) / 3f;
        String[] labels = {"AVG RTT", "JITTER", "CHECK FAIL"};
        String[] values = {
                String.format(Locale.US, "%.0f ms", average),
                String.format(Locale.US, "%.1f ms", jitter),
                String.format(Locale.US, "%.1f%%", failedRate)
        };
        for (int i = 0; i < 3; i++) {
            float left = margin + i * (cardWidth + gap);
            card(canvas, left, cardTop, left + cardWidth, cardBottom,
                    0xFF1C2B3B, 13f * s);
            text(canvas, labels[i], left + 14f * s, cardTop + 25f * s,
                    10f * s, 0xFF93A9BF, true);
            text(canvas, values[i], left + 14f * s, cardTop + 60f * s,
                    20f * s, 0xFFEAF1F8, true);
        }

        float graphLabelY = h * 0.615f;
        float graphTop = h * 0.65f;
        float graphBottom = h * 0.85f;
        float graphLeft = margin;
        float graphRight = w - margin;
        text(canvas, "LATENCY HISTORY  •  LAST 60 CHECKS",
                graphLeft, graphLabelY, 12f * s, 0xFF91A7BE, true);

        setPaint(0xFF2B4055, 1f * s, Paint.Style.STROKE, false);
        paint.setStrokeWidth(1f * s);
        for (int i = 0; i < 4; i++) {
            float y = graphTop + (graphBottom - graphTop) * i / 3f;
            canvas.drawLine(graphLeft, y, graphRight, y, paint);
        }

        if (history.length > 0) {
            long maxValue = 100;
            for (long value : history) {
                if (value > maxValue) maxValue = value;
            }
            maxValue = Math.max(100, ((maxValue + 49) / 50) * 50);

            Path path = new Path();
            boolean drawing = false;
            for (int i = 0; i < history.length; i++) {
                long value = history[i];
                if (value < 0) {
                    drawing = false;
                    continue;
                }
                float x = history.length == 1 ? graphRight
                        : graphLeft + (graphRight - graphLeft)
                        * i / (history.length - 1f);
                float y = graphBottom - Math.min(value, maxValue)
                        / (float) maxValue * (graphBottom - graphTop);
                if (!drawing) {
                    path.moveTo(x, y);
                    drawing = true;
                } else {
                    path.lineTo(x, y);
                }
            }
            setPaint(0xFF55D6A3, 2.8f * s, Paint.Style.STROKE, false);
            paint.setStrokeWidth(2.8f * s);
            canvas.drawPath(path, paint);
        }

        float footerY = h * 0.935f;
        text(canvas, down >= 0
                        ? String.format(Locale.US, "↓  DOWNLOAD  %.1f Mbps", down)
                        : "↓  DOWNLOAD  -- Mbps",
                margin, footerY, 12f * s, 0xFFD9E4EF, true);
        text(canvas, up >= 0
                        ? String.format(Locale.US, "↑  UPLOAD  %.1f Mbps", up)
                        : "↑  UPLOAD  -- Mbps",
                w * 0.48f, footerY, 12f * s, 0xFFD9E4EF, true);
        text(canvas, speedStatus, margin, h * 0.985f,
                9f * s, 0xFF91A7BE, false);
        text(canvas, wifi > -127 ? "WI-FI  " + wifi + " dBm" : "WI-FI  N/A",
                w * 0.64f, footerY, 11f * s, 0xFF9FB3C8, true);
        text(canvas, "LINK " + (link > 0 ? link + " Mbps" : "N/A"),
                w * 0.84f, footerY, 10f * s, 0xFF9FB3C8, true);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
