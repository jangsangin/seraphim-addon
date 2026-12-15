package com.leseraphim.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** ColorOS 설정 화면 모양의 화면 조립 도구 (큰 제목 · 섹션 이름 · 둥근 카드 · 항목) */
public class Ui {
    public final Context c;
    public final Theme t;

    public Ui(Context c, Theme t) { this.c = c; this.t = t; }

    /** 한 화면: 뒤로 버튼(선택) + 큰 제목 + 스크롤 영역. 반환값은 내용을 넣을 세로 레이아웃 */
    public LinearLayout page(ViewGroup root, String title, View.OnClickListener onBack) {
        ScrollView sv = new ScrollView(c);
        sv.setFillViewport(true);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(t.dp(16), t.dp(8), t.dp(16), t.dp(40));
        sv.addView(col, new ScrollView.LayoutParams(-1, -2));

        if (onBack != null) {
            TextView back = new TextView(c);
            back.setText("←");
            back.setTextSize(22);
            back.setTextColor(t.title);
            back.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(t.dark ? 0xFF2C2C2E : 0xFFFFFFFF);
            back.setBackground(new RippleDrawable(ColorStateList.valueOf(t.pressed), bg, null));
            back.setElevation(t.dp(3));
            back.setOnClickListener(onBack);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(t.dp(46), t.dp(46));
            lp.topMargin = t.dp(6);
            lp.bottomMargin = t.dp(4);
            lp.leftMargin = t.dp(2);
            col.addView(back, lp);
        }
        TextView big = new TextView(c);
        big.setText(title);
        big.setTextSize(34);
        big.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        big.setTextColor(t.title);
        big.setSingleLine(true);
        big.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.leftMargin = t.dp(8);
        tl.topMargin = t.dp(onBack == null ? 28 : 10);
        tl.bottomMargin = t.dp(10);
        col.addView(big, tl);

        root.removeAllViews();
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return col;
    }

    public void section(LinearLayout col, String name) {
        TextView tv = new TextView(c);
        tv.setText(name);
        tv.setTextSize(13);
        tv.setTextColor(t.section);
        tv.setPadding(t.dp(14), t.dp(18), t.dp(14), t.dp(8));
        col.addView(tv);
    }

    public LinearLayout card(LinearLayout col) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(t.card);
        bg.setCornerRadius(t.dp(18));
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setPadding(0, t.dp(4), 0, t.dp(4));
        col.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    /** 카드 안의 한 줄. right 가 있으면 오른쪽에 붙임 */
    public LinearLayout row(LinearLayout card, String title, String summary, View right, View.OnClickListener click) {
        if (card.getChildCount() > 0) {
            View d = new View(c);
            d.setBackgroundColor(t.divider);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, Math.max(1, t.dp(0.5f)));
            dl.leftMargin = t.dp(20);
            dl.rightMargin = t.dp(20);
            card.addView(d, dl);
        }
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(t.dp(20), t.dp(14), t.dp(18), t.dp(14));
        row.setMinimumHeight(t.dp(58));
        if (click != null) {
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(t.pressed), null,
                    new GradientDrawable() {{ setColor(0xFFFFFFFF); }}));
            row.setOnClickListener(click);
        }
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView tt = new TextView(c);
        tt.setText(title);
        tt.setTextSize(17);
        tt.setTextColor(t.title);
        texts.addView(tt);
        if (summary != null && !summary.isEmpty()) {
            TextView st = new TextView(c);
            st.setText(summary);
            st.setTextSize(13.5f);
            st.setTextColor(t.summary);
            st.setLineSpacing(t.dp(2), 1f);
            st.setPadding(0, t.dp(3), 0, 0);
            texts.addView(st);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (right != null) {
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
            rl.leftMargin = t.dp(14);
            row.addView(right, rl);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** 제목·설명 + 오른쪽 값 표시, 아래에 슬라이더가 붙는 항목. 반환: 값 표시 TextView */
    public TextView sliderRow(LinearLayout card, String title, String summary, String valueText, View slider) {
        TextView v = new TextView(c);
        v.setText(valueText);
        v.setTextSize(15);
        v.setTextColor(t.summary);
        LinearLayout row = row(card, title, summary, v, null);
        row.setPadding(t.dp(20), t.dp(14), t.dp(20), t.dp(4));
        LinearLayout wrap = new LinearLayout(c);
        wrap.setPadding(t.dp(20), t.dp(6), t.dp(20), t.dp(16));
        wrap.addView(slider, new LinearLayout.LayoutParams(-1, -2));
        card.addView(wrap, new LinearLayout.LayoutParams(-1, -2));
        return v;
    }

    /** 오른쪽에 현재 선택값 + ⌄ 를 보여주는 목록 선택 항목. 반환: 값 표시 TextView */
    public TextView choiceRow(LinearLayout card, String title, String summary, String current, View.OnClickListener click) {
        TextView v = new TextView(c);
        v.setText(current + "  ⌄");
        v.setTextSize(15);
        v.setTextColor(t.summary);
        row(card, title, summary, v, click);
        return v;
    }

    /** 오른쪽 화살표 표시 (하위 화면 이동 항목) */
    public TextView arrow() {
        TextView a = new TextView(c);
        a.setText("›");
        a.setTextSize(22);
        a.setTextColor(t.summary);
        return a;
    }

    /** 카드 아래 작은 안내 문구 */
    public void footnote(LinearLayout col, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTextColor(t.summary);
        tv.setLineSpacing(t.dp(2), 1f);
        tv.setPadding(t.dp(14), t.dp(10), t.dp(14), 0);
        col.addView(tv);
    }
}
