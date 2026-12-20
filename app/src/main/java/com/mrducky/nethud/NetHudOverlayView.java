package com.mrducky.nethud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

public class NetHudOverlayView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF panel = new RectF();
    private String current = "--";
    private double average, jitter, loss, down, up;
    private int wifi, link;
    private long[] history = new long[0];

    public NetHudOverlayView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setMetrics(String current, double average, double jitter, double loss,
                           double down, double up, int wifi, int link, long[] history) {
        this.current = current;
        this.average = average;
        this.jitter = jitter;
        this.loss = loss;
        this.down = down;
        this.up = up;
        this.wifi = wifi;
        this.link = link;
        this.history = history == null ? new long[0] : history.clone();
        invalidate();
    }

    private void paint(Canvas c, int color, float size, Paint.Style style) {
        p.setColor(color);
        p.setTextSize(size);
        p.setStyle(style);
        p.setStrokeWidth(1.5f);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight();
        panel.set(0, 0, w, h);
        paint(canvas, 0xE916202D, 12*s, Paint.Style.FILL);
        canvas.drawRoundRect(panel, 14*s, 14*s, p);

        paint(canvas, 0xFF70B7FF, 12*s, Paint.Style.FILL);
        canvas.drawText("N E T H U D  /  NETWORK", 14*s, 22*s, p);
        paint(canvas, 0xFFFFFFFF, 23*s, Paint.Style.FILL);
        canvas.drawText(current, 14*s, 49*s, p);
        paint(canvas, 0xFFB8C9DA, 10*s, Paint.Style.FILL);
        canvas.drawText(String.format(Locale.US, "AVG %.0f ms   JITTER %.1f ms   LOSS %.1f%%",
                average, jitter, loss), 14*s, 65*s, p);

        float left = 14*s, right = w - 14*s, top = 78*s, bottom = 139*s;
        paint(canvas, 0xFF35485D, 1*s, Paint.Style.STROKE);
        for (int i=0; i<3; i++) {
            float y = top + (bottom-top)*i/2f;
            canvas.drawLine(left, y, right, y, p);
        }
        if (history.length > 1) {
            long max = 100;
            for (long v : history) max = Math.max(max, v);
            max = Math.min(Math.max(max, 150), 1000);
            Path path = new Path();
            for (int i=0; i<history.length; i++) {
                float x = left + (right-left)*i/(history.length-1f);
                float y = bottom - (float)Math.min(history[i], max)/(float)max*(bottom-top);
                if (i==0) path.moveTo(x,y); else path.lineTo(x,y);
            }
            paint(canvas, 0xFF55D6A3, 2*s, Paint.Style.STROKE);
            p.setStrokeWidth(2.5f*s);
            canvas.drawPath(path,p);
        }
        paint(canvas, 0xFFB8C9DA, 9*s, Paint.Style.FILL);
        canvas.drawText("RECENT TCP RTT (ms)", left, 151*s, p);
        canvas.drawText(String.format(Locale.US, "↓ %.1f KB/s   ↑ %.1f KB/s",
                down, up), left, 169*s, p);
        canvas.drawText(String.format(Locale.US, "Wi-Fi %d dBm   Link %s",
                wifi, link > 0 ? link + " Mbps" : "N/A"), left, 182*s, p);
    }
}
