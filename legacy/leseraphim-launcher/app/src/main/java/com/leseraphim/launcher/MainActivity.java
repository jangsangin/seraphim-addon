package com.leseraphim.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.leseraphim.launcher.ui.CouiSlider;
import com.leseraphim.launcher.ui.CouiSwitch;
import com.leseraphim.launcher.ui.Theme;
import com.leseraphim.launcher.ui.Ui;

import java.util.ArrayDeque;

/** 모듈 설정 화면 */
public class MainActivity extends Activity {
    private FrameLayout root;
    private Theme theme;
    private Ui ui;
    private SharedPreferences prefs;
    private boolean moduleActive;
    private final ArrayDeque<Runnable> stack = new ArrayDeque<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        theme = new Theme(this);
        ui = new Ui(this, theme);
        prefs = openPrefs();

        root = new FrameLayout(this);
        root.setBackgroundColor(theme.bg);
        root.setFitsSystemWindows(true);
        setContentView(root);
        getWindow().setStatusBarColor(theme.bg);
        getWindow().setNavigationBarColor(theme.bg);
        WindowInsetsController ic = getWindow().getInsetsController();
        if (ic != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ic.setSystemBarsAppearance(theme.dark ? 0 : light, light);
        }
        open(this::showMain);
    }

    /** LSPosed가 모듈을 켜 둔 경우에만 MODE_WORLD_READABLE 이 허용됨 → 활성 여부 판단에도 사용 */
    @SuppressWarnings("deprecation")
    private SharedPreferences openPrefs() {
        try {
            SharedPreferences p = getSharedPreferences(Prefs.FILE, Context.MODE_WORLD_READABLE);
            moduleActive = true;
            return p;
        } catch (SecurityException e) {
            moduleActive = false;
            return getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
        }
    }

    private void open(Runnable page) {
        stack.push(page);
        page.run();
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.pop();
            stack.peek().run();
        } else {
            super.onBackPressed();
        }
    }

    // ───────────── 메인 화면 ─────────────
    private void showMain() {
        LinearLayout col = ui.page(root, "LeSeraphim 런처", null);

        if (!moduleActive) {
            ui.section(col, "모듈 상태");
            LinearLayout warn = ui.card(col);
            ui.row(warn, "모듈이 활성화되지 않았습니다",
                    "LSPosed에서 이 모듈을 켜고 범위에 \"시스템 홈 앱\"(com.android.launcher)을 선택한 뒤 이 앱을 다시 여세요.",
                    null, null);
        }

        ui.section(col, "Powered By LeSeraphim");
        LinearLayout top = ui.card(col);
        ui.row(top, "런처 재시작", "방금 바꾼 설정을 적용합니다. 홈 화면이 잠시 다시 열립니다.",
                null, v -> restartLauncher());

        ui.section(col, "기능");
        LinearLayout f = ui.card(col);
        ui.row(f, "애니메이션", "앱 애니메이션 곡선 · 레이어 애니메이션 · 아이콘 등장 애니메이션", ui.arrow(),
                v -> open(this::showAnimation));
        ui.row(f, "하단 바", "하단 바 아이콘 최대 개수", ui.arrow(),
                v -> open(this::showDock));
        ui.row(f, "폴더", "자유 폴더 · 폴더 크기별 모서리", ui.arrow(),
                v -> open(this::showFolder));
        ui.row(f, "검색창", "Google 검색창 메뉴 · 애니메이션 · 배치 · 크기", ui.arrow(),
                v -> open(this::showSearchBar));
    }

    // ───────────── 검색창 화면 ─────────────
    private void showSearchBar() {
        LinearLayout col = ui.page(root, "검색창", v -> onBackPressed());
        ui.section(col, "하단 검색창");
        LinearLayout card = ui.card(col);
        switchRow(card, "Google 검색창 메뉴",
                "하단 Google 검색창을 길게 눌렀을 때 \"검색 설정\"을 숨기고 \"모양 사용자 지정\"만 남깁니다. 누르면 Google 검색창 꾸미기 화면을 엽니다",
                Prefs.QSB_GOOGLE_CUSTOMIZE);
        switchRow(card, "열기/닫기 애니메이션",
                "하단 검색창에서 연 Google 화면을 뒤로 가기나 홈 제스처로 닫으면 화면이 검색창 모양으로 줄어들며 들어갑니다",
                Prefs.QSB_ANIM);
        switchRow(card, "배치 초기화 없이 켜고 끄기",
                "설정에서 하단 검색창을 켜고 끌 때 \"홈 화면 배치 초기화\" 경고와 아이콘 재배치를 막아 바로 바뀌게 합니다",
                Prefs.QSB_NO_RELAYOUT);
        switchRow(card, "검색창 원래 크기 유지",
                "순정이 하단 검색창 위젯을 살짝 줄여 그리는 것을 막아 원래 크기로 보이게 합니다",
                Prefs.QSB_KEEP_SIZE);
        ui.footnote(col, "하단 검색창이 Google 검색 위젯일 때 동작합니다. 설정을 바꾼 뒤 \"런처 재시작\"을 눌러야 적용됩니다.");
    }

    // ───────────── 애니메이션 화면 ─────────────
    private void showAnimation() {
        LinearLayout col = ui.page(root, "애니메이션", v -> onBackPressed());

        ui.section(col, "애니메이션 스타일");
        LinearLayout style = ui.card(col);
        int cur = Math.max(0, Math.min(Prefs.CURVE_NAMES.length - 1, prefs.getInt(Prefs.APP_CURVE, 0)));
        final TextView[] curveText = new TextView[1];
        curveText[0] = ui.choiceRow(style, "앱 애니메이션 곡선",
                "앱 열기/닫기와 홈으로 돌아갈 때 창이 움직이는 느낌을 바꿉니다", Prefs.CURVE_NAMES[cur], v -> {
                    int now = prefs.getInt(Prefs.APP_CURVE, 0);
                    String[] items = new String[Prefs.CURVE_NAMES.length];
                    for (int i = 0; i < items.length; i++) items[i] = Prefs.CURVE_NAMES[i] + " — " + Prefs.CURVE_DESC[i];
                    new AlertDialog.Builder(this)
                            .setTitle("앱 애니메이션 곡선")
                            .setSingleChoiceItems(items, now, (d, which) -> {
                                prefs.edit().putInt(Prefs.APP_CURVE, which).apply();
                                curveText[0].setText(Prefs.CURVE_NAMES[which] + "  ⌄");
                                d.dismiss();
                                toast("런처를 재시작하면 적용됩니다");
                            })
                            .setNegativeButton("취소", null)
                            .show();
                });
        switchRow(style, "레이어 애니메이션 수정",
                "앱 열기/닫기 애니메이션에서 아이콘 가장자리 픽셀을 자연스럽게 확장합니다. 순정에서 제외된 앱에도 적용합니다",
                Prefs.LAYER_ANIM_FIX);

        ui.section(col, "아이콘 등장 애니메이션");
        LinearLayout unlock = ui.card(col);
        switchRow(unlock, "등장 애니메이션 끄기",
                "잠금 해제 시 아이콘이 날아오는 애니메이션을 끕니다.",
                Prefs.DISABLE_UNLOCK_ANIM);

        ui.footnote(col, "설정을 바꾼 뒤 처음 화면의 \"런처 재시작\"을 눌러야 적용됩니다.");
    }

    // ───────────── 하단 바 화면 ─────────────
    private void showDock() {
        LinearLayout col = ui.page(root, "하단 바", v -> onBackPressed());
        ui.section(col, "하단 바 아이콘");
        LinearLayout card = ui.card(col);
        sliderRow(card, "하단 바 아이콘 최대 개수",
                "하단 바 아이콘 최대 5개 제한을 해제합니다. 값을 줄이기 전에 남는 아이콘을 하단 바 밖으로 옮기세요. 그렇지 않으면 제거됩니다. 간편 모드에서는 적용되지 않습니다",
                Prefs.HOTSEAT_MAX, 5, 8, 1, Prefs.HOTSEAT_DEFAULT, "개", true);
        ui.footnote(col, "아이콘이 많을수록 하단 바 아이콘이 자동으로 작아집니다. 설정을 바꾼 뒤 \"런처 재시작\"을 눌러야 적용됩니다.");
    }

    // ───────────── 폴더 화면 ─────────────
    private void showFolder() {
        LinearLayout col = ui.page(root, "폴더", v -> onBackPressed());
        ui.section(col, "레이아웃");
        LinearLayout layout = ui.card(col);
        switchRow(layout, "자유 폴더",
                "폴더를 길게 누르고 오른쪽 아래를 끌어 모양을 바꿉니다. 1×1부터 4×4까지 가장 가까운 크기로 맞춰집니다",
                Prefs.FREE_FOLDER);
        ui.section(col, "모서리");
        LinearLayout card = ui.card(col);
        for (String size : Prefs.FOLDER_SIZES) {
            String label = size.replace("x", "×") + " 폴더 모서리";
            sliderRow(card, label, null, Prefs.FOLDER_RADIUS_PREFIX + size, 0, 150, 5, 100, "", false);
        }
        ui.footnote(col, "100은 순정 그대로, 0은 직각입니다. 크기는 가로×세로 칸 수입니다. 설정을 바꾼 뒤 \"런처 재시작\"을 눌러야 적용됩니다.");
    }

    private void sliderRow(LinearLayout card, String title, String summary, String key,
                           int min, int max, int step, int def, String unit, boolean dots) {
        int value = prefs.getInt(key, def);
        CouiSlider sl = new CouiSlider(this, theme, min, max, step, value, dots);
        TextView tv = ui.sliderRow(card, title, summary, sl.getValue() + unit, sl);
        sl.setListener(new CouiSlider.Listener() {
            @Override
            public void onChanging(int v) {
                tv.setText(v + unit);
            }

            @Override
            public void onChanged(int v) {
                if (prefs.getInt(key, def) == v) return;
                prefs.edit().putInt(key, v).apply();
                toast("런처를 재시작하면 적용됩니다");
            }
        });
    }

    private void switchRow(LinearLayout card, String title, String summary, String key) {
        CouiSwitch sw = new CouiSwitch(this, theme);
        sw.setChecked(prefs.getBoolean(key, false), false);
        sw.setOnChange(on -> {
            prefs.edit().putBoolean(key, on).apply();
            toast("런처를 재시작하면 적용됩니다");
        });
        ui.row(card, title, summary, sw, v -> sw.performClick());
    }

    // ───────────── 런처 재시작 (루트 필요) ─────────────
    private void restartLauncher() {
        new Thread(() -> {
            boolean ok;
            try {
                Process p = Runtime.getRuntime().exec(new String[]{
                        "su", "-c", "am force-stop " + Prefs.LAUNCHER_PKG});
                ok = p.waitFor() == 0;
            } catch (Exception e) {
                ok = false;
            }
            final boolean result = ok;
            new Handler(Looper.getMainLooper()).post(() ->
                    toast(result ? "런처를 재시작했습니다" : "루트 권한이 필요합니다. KernelSU에서 이 앱에 루트를 허용하세요"));
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        recreate();
    }
}
