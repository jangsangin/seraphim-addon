package com.leseraphim.launcher.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.util.TypedValue;

/** 밝은/어두운 모드 색상과 dp 변환 */
public class Theme {
    public final boolean dark;
    public final int bg, card, title, summary, section, divider, accent, switchOff, pressed, iconBg;
    private final float density;

    public Theme(Context c) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        density = c.getResources().getDisplayMetrics().density;
        accent = 0xFF0A7AFF;
        if (dark) {
            bg = 0xFF000000; card = 0xFF1C1C1E; title = 0xEBFFFFFF; summary = 0x8CFFFFFF;
            section = 0x8CFFFFFF; divider = 0x1FFFFFFF; switchOff = 0xFF3A3A3C; pressed = 0x14FFFFFF;
            iconBg = 0xFF2C2C2E;
        } else {
            bg = 0xFFF0F1F5; card = 0xFFFFFFFF; title = 0xE6000000; summary = 0x8C000000;
            section = 0x80000000; divider = 0x14000000; switchOff = 0xFFDCDCDC; pressed = 0x0D000000;
            iconBg = 0xFFFFFFFF;
        }
    }

    public int dp(float v) {
        return Math.round(v * density);
    }

    public float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }
}
