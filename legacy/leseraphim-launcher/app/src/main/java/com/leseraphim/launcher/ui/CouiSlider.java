package com.leseraphim.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** ColorOS 설정 스타일 굵은 슬라이더 (파란 진행 + 흰 손잡이, 단계 점 표시 선택) */
public class CouiSlider extends View {
    public interface Listener {
        void onChanging(int value);
        void onChanged(int value);
    }

    private final Theme t;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int min, max, step;
    private final boolean showDots;
    private int value;
    private Listener listener;

    public CouiSlider(Context c, Theme t, int min, int max, int step, int value, boolean showDots) {
        super(c);
        this.t = t;
        this.min = min;
        this.max = max;
        this.step = Math.max(1, step);
        this.showDots = showDots;
        this.value = clamp(value);
        track.setColor(t.dark ? 0xFF3A3A3C : 0xFFE3E3E6);
        fill.setColor(t.accent);
        knob.setColor(0xFFFFFFFF);
        knob.setShadowLayer(t.dp(1.5f), 0, t.dp(0.5f), 0x33000000);
        dot.setColor(t.dark ? 0x66FFFFFF : 0x40000000);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setListener(Listener l) { listener = l; }
    public int getValue() { return value; }

    private int clamp(int v) {
        v = Math.max(min, Math.min(max, v));
        return min + Math.round((v - min) / (float) step) * step;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), t.dp(30));
    }

    private float fraction() {
        return max == min ? 0 : (value - min) / (float) (max - min);
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight();
        float radius = h / 2f;
        r.set(0, 0, getWidth(), h);
        c.drawRoundRect(r, radius, radius, track);
        float knobR = radius - t.dp(4);
        float cx = radius + (getWidth() - 2 * radius) * fraction();
        if (showDots) {
            int n = (max - min) / step;
            for (int i = 0; i <= n; i++) {
                float x = radius + (getWidth() - 2 * radius) * i / (float) n;
                c.drawCircle(x, h / 2f, t.dp(2.5f), dot);
            }
        }
        if (!showDots) {
            r.set(0, 0, cx + radius, h);
            fill.setAlpha(isEnabled() ? 255 : 90);
            c.drawRoundRect(r, radius, radius, fill);
        }
        c.drawCircle(cx, h / 2f, knobR, knob);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
            case MotionEvent.ACTION_MOVE: {
                float radius = getHeight() / 2f;
                float f = (e.getX() - radius) / Math.max(1f, getWidth() - 2 * radius);
                int v = clamp(Math.round(min + f * (max - min)));
                if (v != value) {
                    value = v;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    invalidate();
                    if (listener != null) listener.onChanging(value);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                if (listener != null) listener.onChanged(value);
                return true;
        }
        return super.onTouchEvent(e);
    }
}
