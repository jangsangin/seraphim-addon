package com.leseraphim.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.PathInterpolator;

/** ColorOS 설정 스타일 스위치 (알약 모양 트랙 + 흰 원형 손잡이) */
public class CouiSwitch extends View {
    public interface OnChange { void onChange(boolean checked); }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private boolean checked;
    private float progress; // 0=꺼짐, 1=켜짐
    private ValueAnimator anim;
    private OnChange listener;

    public CouiSwitch(Context c, Theme theme) {
        super(c);
        this.theme = theme;
        thumb.setColor(0xFFFFFFFF);
        thumb.setShadowLayer(theme.dp(1.5f), 0, theme.dp(0.5f), 0x33000000);
        setLayerType(LAYER_TYPE_SOFTWARE, thumb);
        setOnClickListener(v -> setChecked(!checked, true));
    }

    public void setOnChange(OnChange l) { listener = l; }
    public boolean isChecked() { return checked; }

    public void setChecked(boolean value, boolean fromUser) {
        if (value == checked && anim == null) { progress = value ? 1 : 0; invalidate(); return; }
        checked = value;
        if (anim != null) anim.cancel();
        if (!fromUser) { progress = value ? 1 : 0; invalidate(); }
        else {
            anim = ValueAnimator.ofFloat(progress, value ? 1 : 0);
            anim.setDuration(220);
            anim.setInterpolator(new PathInterpolator(0.3f, 0f, 0.1f, 1f));
            anim.addUpdateListener(a -> { progress = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
            if (listener != null) listener.onChange(value);
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(theme.dp(52), theme.dp(32));
    }

    @Override
    protected void onDraw(Canvas c) {
        float pad = theme.dp(2);
        float h = getHeight() - pad * 2;
        rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        int color = blend(theme.switchOff, theme.accent, progress);
        if (!isEnabled()) color = (color & 0x00FFFFFF) | 0x66000000;
        track.setColor(color);
        c.drawRoundRect(rect, h / 2, h / 2, track);
        float r = h / 2 - theme.dp(2.5f);
        float startX = pad + h / 2, endX = getWidth() - pad - h / 2;
        c.drawCircle(startX + (endX - startX) * progress, getHeight() / 2f, r, thumb);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, aa = (a >>> 24);
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255, ba = (b >>> 24);
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
}
