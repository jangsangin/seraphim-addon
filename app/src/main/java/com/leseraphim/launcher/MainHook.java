package com.leseraphim.launcher;

import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ColorOS 시스템 홈 앱(com.android.launcher 17.5.x) 후킹.
 * 설정 값은 런처 프로세스가 시작될 때 한 번 읽음 → 바꾼 뒤에는 런처를 재시작해야 적용됨.
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "LeSeraphimLauncher: ";

    // 순정 런처가 잠금 해제 애니메이션을 끌 때 읽는 시스템 속성 (런처 자체 분기 사용)
    private static final String PROP_DISABLE_UNLOCK = "debug.launcher.disable_unlock_animation";
    private static final String CLS_EXT_BLACKLIST =
            "com.android.launcher3.anim.floatingdrawable.ExtentedDrawableBlackList";
    private static final String CLS_LAUNCH_RUNNER =
            "com.android.launcher3.anim.engine.factory.AppLaunchAnimRunner";
    private static final String CLS_SPRING_CHANNEL =
            "com.android.quickstep.util.animation.CustomRectFSpringAnim$SpringChannel";
    private static final String CLS_EXPAND_CONFIG = "com.android.launcher3.hotseat.expand.ExpandConfig";
    private static final String CLS_PREVIEW_BG = "com.android.launcher3.folder.OplusPreviewBackground";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!Prefs.LAUNCHER_PKG.equals(lpparam.packageName)) return;
        ClassLoader cl = lpparam.classLoader;

        XSharedPreferences prefs = new XSharedPreferences(Prefs.MODULE_PKG, Prefs.FILE);
        prefs.reload();
        log("loaded, prefsReadable=" + prefs.getFile().canRead());

        if (prefs.getBoolean(Prefs.DISABLE_UNLOCK_ANIM, false)) hookUnlockAnim(cl);
        if (prefs.getBoolean(Prefs.LAYER_ANIM_FIX, false)) hookLayerFix(cl);

        int curve = prefs.getInt(Prefs.APP_CURVE, 0);
        if (curve > 0) hookAppCurve(cl, curve);

        int hotseatMax = prefs.getInt(Prefs.HOTSEAT_MAX, Prefs.HOTSEAT_DEFAULT);
        if (hotseatMax != Prefs.HOTSEAT_DEFAULT) hookHotseatMax(cl, hotseatMax - Prefs.HOTSEAT_DEFAULT);

        Map<String, Float> folderScale = new HashMap<>();
        for (String size : Prefs.FOLDER_SIZES) {
            int pct = prefs.getInt(Prefs.FOLDER_RADIUS_PREFIX + size, 100);
            if (pct != 100) folderScale.put(size, pct / 100f);
        }
        if (!folderScale.isEmpty()) hookFolderRadius(cl, folderScale);

        if (prefs.getBoolean(Prefs.QSB_GOOGLE_CUSTOMIZE, false)) SearchBarHook.hookMenu(cl);
        if (prefs.getBoolean(Prefs.QSB_ANIM, false)) SearchBarHook.hookAnimation(cl);
        if (prefs.getBoolean(Prefs.QSB_NO_RELAYOUT, false))
            SearchBarExtraHook.hookLayoutCompat(cl, lpparam.appInfo.sourceDir);
        if (prefs.getBoolean(Prefs.QSB_KEEP_SIZE, false)) SearchBarExtraHook.hookKeepSize(cl);

        // 홈 화면 회전 스위치는 시스템 런처 설정 화면에 들어가므로 항상 후킹 (켜고 끄기는 런처 설정에서)
        HomeRotationHook.hook(cl);

        if (prefs.getBoolean(Prefs.FREE_FOLDER, false)) {
            hookFreeFolder(cl);
            hookFolderPreviewGrid(cl);
        }
    }

    // ───────────── 자유 폴더 ─────────────

    /**
     * 순정은 폴더 크기 조절 틀에서 1×1 ↔ 2×2 만 전환함.
     * 폴더일 때 크기 계산 함수(visualizeResizeForDelta)를 대신 처리해서
     * 손가락 이동 거리로 목표 칸 수를 정하고, 순정의 반영 단계(공간 확인 → 크기 반영 → 애니메이션)를 그대로 호출함.
     */
    private void hookFreeFolder(ClassLoader cl) {
        try {
            final Class<?> frameCls = XposedHelpers.findClass("com.android.launcher.layout.ItemResizeFrame", cl);
            final Class<?> folderIconCls = XposedHelpers.findClass("com.android.launcher3.folder.FolderIcon", cl);
            final Class<?> animMgrCls = folderIconCls.getDeclaredMethod("getResizeAnimManager").getReturnType();
            final Class<?> cellAndSpanCls = XposedHelpers.findClass("com.android.launcher3.util.CellAndSpan", cl);
            final Class<?> cellLayoutCls = XposedHelpers.findClass("com.android.launcher3.CellLayout", cl);

            Method check = null, apply = null, animate = null;
            java.lang.reflect.Field spanField = null, layoutField = null;
            for (Method m : animMgrCls.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 4 && p[0] == int.class && p[1] == int.class && p[2] == int.class && p[3] == int.class) {
                    if (m.getReturnType() == boolean.class) check = m;
                    else if (m.getReturnType() == void.class) apply = m;
                } else if (p.length == 5 && p[0] == int.class && p[1] == int.class && p[2] == float.class
                        && p[3] == float.class && p[4] == boolean.class && m.getReturnType() == void.class) {
                    animate = m;
                }
            }
            for (java.lang.reflect.Field f : animMgrCls.getDeclaredFields()) {
                if (f.getType() == cellAndSpanCls) spanField = f;
                else if (f.getType() == cellLayoutCls) layoutField = f;
            }
            if (check == null || apply == null || animate == null || spanField == null || layoutField == null)
                throw new NoSuchMethodException("resize manager members not found");
            // 크기 관리자는 폴더가 아니라 틀(ItemResizeFrame)이 들고 있음 → 타입으로 필드를 찾음
            java.lang.reflect.Field mgrField = null;
            for (java.lang.reflect.Field f : frameCls.getDeclaredFields()) {
                if (f.getType() == animMgrCls) { mgrField = f; break; }
            }
            if (mgrField != null) mgrField.setAccessible(true);
            final java.lang.reflect.Field fMgr = mgrField;
            for (Method m : new Method[]{check, apply, animate}) m.setAccessible(true);
            spanField.setAccessible(true);
            layoutField.setAccessible(true);
            final Method fCheck = check, fApply = apply, fAnimate = animate;
            final java.lang.reflect.Field fSpan = spanField, fLayout = layoutField;

            // 새 터치가 시작되면 시작 크기를 다시 기록하도록 초기화
            XC_MethodHook resetStart = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    android.view.MotionEvent ev = (android.view.MotionEvent) param.args[0];
                    if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                        XposedHelpers.removeAdditionalInstanceField(param.thisObject, "lsStart");
                    }
                }
            };
            for (String name : new String[]{"onControllerTouchEvent", "onControllerInterceptTouchEvent", "onTouchEvent"}) {
                try {
                    XposedHelpers.findAndHookMethod(frameCls, name, android.view.MotionEvent.class, resetStart);
                } catch (Throwable ignored) {
                }
            }

            XposedHelpers.findAndHookMethod(frameCls, "visualizeResizeForDelta", int.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    Object frame = param.thisObject;
                    Object item = XposedHelpers.callMethod(frame, "getItemView");
                    logOnce("ffCall", "free folder: visualize called, item=" + (item == null ? "null" : item.getClass().getName()));
                    if (!folderIconCls.isInstance(item)) return; // 폴더가 아니면 순정 처리
                    Object mgr = fMgr != null ? fMgr.get(frame) : null;
                    if (mgr == null) mgr = XposedHelpers.callMethod(item, "getResizeAnimManager");
                    if (mgr == null) { logLimited("ffNoMgr", 3, "free folder: no resize manager"); return; }
                    Object cs = fSpan.get(mgr);
                    Object layout = fLayout.get(mgr);
                    if (cs == null || layout == null) { logOnce("ffNoCs", "free folder: span/layout null " + cs + " " + layout); return; }

                    int cellX = XposedHelpers.getIntField(cs, "cellX");
                    int cellY = XposedHelpers.getIntField(cs, "cellY");
                    // 현재 크기: 이번 틀에서 직접 바꾼 값이 있으면 그것, 없으면 순정 기록
                    int[] applied = (int[]) XposedHelpers.getAdditionalInstanceField(frame, "lsCur");
                    int curX = applied != null ? applied[0] : XposedHelpers.getIntField(cs, "spanX");
                    int curY = applied != null ? applied[1] : XposedHelpers.getIntField(cs, "spanY");

                    int[] start = (int[]) XposedHelpers.getAdditionalInstanceField(frame, "lsStart");
                    if (start == null) {
                        start = new int[]{curX, curY};
                        XposedHelpers.setAdditionalInstanceField(frame, "lsStart", start);
                    }

                    int dx = (Integer) param.args[0];
                    int dy = (Integer) param.args[1];
                    if (dx == 0 && dy == 0) {
                        // 손을 뗄 때 (0,0) 으로 한 번 더 불림 → 크기는 그대로 두고, 다음 드래그는 현재 크기에서 시작
                        XposedHelpers.removeAdditionalInstanceField(frame, "lsStart");
                        // 이번 드래그에서 크기를 바꿨다면, 크기 애니메이션이 끝난 뒤 순정 크기 변경 처리로 미리보기를 다시 만듦
                        // (순정은 같은 가로형 안에서 바뀌면 이걸 부르지 않아 이전 배치가 남음)
                        if (XposedHelpers.getAdditionalInstanceField(frame, "lsChanged") != null) {
                            XposedHelpers.removeAdditionalInstanceField(frame, "lsChanged");
                            commitSpan(frame, item);
                            rebuildPreviewLater(item);
                        }
                        param.setResult(null);
                        return;
                    }
                    android.view.View layoutView = (android.view.View) layout;
                    float pitchX = (Integer) XposedHelpers.callMethod(layout, "getCellWidth") + borderSpace(layout, true);
                    float pitchY = (Integer) XposedHelpers.callMethod(layout, "getCellHeight") + borderSpace(layout, false);
                    if (layoutView.getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL) dx = -dx;

                    int wantX = Math.max(1, Math.round(start[0] + dx / Math.max(1f, pitchX)));
                    int wantY = Math.max(1, Math.round(start[1] + dy / Math.max(1f, pitchY)));
                    int countX = (Integer) XposedHelpers.callMethod(layout, "getCountX");
                    int countY = (Integer) XposedHelpers.callMethod(layout, "getCountY");
                    int[] target = nearestSpan(wantX, wantY, countX - cellX, countY - cellY);

                    param.setResult(null); // 순정의 1×1 ↔ 2×2 규칙은 건너뜀
                    logLimited("ffCalc" + wantX + "x" + wantY + "/" + curX + "x" + curY, 1, "free folder: d=" + dx + "," + dy + " pitch=" + pitchX + "," + pitchY
                            + " start=" + start[0] + "x" + start[1] + " cur=" + curX + "x" + curY
                            + " want=" + wantX + "x" + wantY + " target=" + (target == null ? "null" : target[0] + "x" + target[1])
                            + " cell=" + cellX + "," + cellY + " grid=" + countX + "x" + countY);
                    if (target == null || (target[0] == curX && target[1] == curY)) return;

                    if (!(Boolean) fCheck.invoke(mgr, cellX, cellY, target[0], target[1])) {
                        logLimited("ffNoSpace", 3, "free folder: no space for " + target[0] + "x" + target[1]);
                        return;
                    }
                    try {
                        Object params = XposedHelpers.callMethod(item, "getParams");
                        XposedHelpers.setBooleanField(params, "k", true);
                    } catch (Throwable ignored) {
                    }
                    rememberSpan(item, target[0], target[1]);
                    fApply.invoke(mgr, cellX, cellY, target[0], target[1]);
                    fAnimate.invoke(mgr, target[0], target[1], 0f, 0f, false);
                    XposedHelpers.setAdditionalInstanceField(frame, "lsCur", new int[]{target[0], target[1]});
                    XposedHelpers.setAdditionalInstanceField(frame, "lsChanged", Boolean.TRUE);
                    logLimited("freeFolderResize", 20, "free folder resize " + curX + "x" + curY + " -> " + target[0] + "x" + target[1]);
                }
            });
            XposedBridge.hookAllMethods(frameCls, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    XposedHelpers.removeAdditionalInstanceField(param.thisObject, "lsCur");
                    XposedHelpers.removeAdditionalInstanceField(param.thisObject, "lsStart");
                    try {
                        Object item = XposedHelpers.callMethod(param.thisObject, "getItemView");
                        logLimited("ffShow", 5, "free folder: resize frame shown for " + (item == null ? "null" : item.getClass().getName()));
                    } catch (Throwable ignored) {
                    }
                }
            });
            // 순정은 크기 조절을 끝낼 때 자기 규칙(1×1↔2×2)대로 폴더 크기를 되돌림 →
            // 자유 폴더로 정한 크기와 다른 값으로 바꾸려 하면 정한 크기로 유지
            XposedHelpers.findAndHookMethod("com.android.launcher3.model.data.ItemInfo", cl, "setSpanXY",
                    int.class, int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            int[] want;
                            synchronized (sDesiredSpan) {
                                want = sDesiredSpan.get(param.thisObject);
                            }
                            if (want == null) return;
                            if ((Integer) param.args[0] == want[0] && (Integer) param.args[1] == want[1]) return;
                            logLimited("ffKeep", 10, "free folder: kept " + want[0] + "x" + want[1] + " (stock tried "
                                    + param.args[0] + "x" + param.args[1] + ")");
                            param.args[0] = want[0];
                            param.args[1] = want[1];
                        }
                    });
            log("free folder hook ok");
        } catch (Throwable t) {
            log("free folder hook failed: " + t);
        }
    }

    /** 자유 폴더로 정한 크기 (폴더 정보 → 가로, 세로) */
    private static final java.util.WeakHashMap<Object, int[]> sDesiredSpan = new java.util.WeakHashMap<>();

    private static void rememberSpan(Object folderIcon, int sx, int sy) {
        try {
            Object info = XposedHelpers.callMethod(folderIcon, "getTag");
            if (info == null) return;
            synchronized (sDesiredSpan) {
                sDesiredSpan.put(info, new int[]{sx, sy});
            }
        } catch (Throwable t) {
            logOnce("ffRememberErr", "free folder: remember failed " + t);
        }
    }

    /** 손을 뗄 때 바꾼 크기를 런처 데이터베이스에 저장 (순정은 1×1·2×2 외 크기를 저장하지 않음) */
    private static void commitSpan(Object frame, Object folderIcon) {
        try {
            Object info = XposedHelpers.callMethod(folderIcon, "getTag");
            int[] want;
            synchronized (sDesiredSpan) {
                want = sDesiredSpan.get(info);
            }
            if (info == null || want == null) return;
            Object launcher = XposedHelpers.callMethod(frame, "getLauncher");
            Object writer = XposedHelpers.callMethod(launcher, "getModelWriter");
            int container = XposedHelpers.getIntField(info, "container");
            int screenId = XposedHelpers.getIntField(info, "screenId");
            int cellX = (Integer) XposedHelpers.callMethod(info, "getCellX");
            int cellY = (Integer) XposedHelpers.callMethod(info, "getCellY");
            XposedHelpers.callMethod(writer, "modifyItemInDatabase", info, container, screenId, cellX, cellY, want[0], want[1]);
            log("free folder: saved " + want[0] + "x" + want[1] + " at " + cellX + "," + cellY);
        } catch (Throwable t) {
            logOnce("ffCommitErr", "free folder: save failed " + t);
        }
    }

    /**
     * 폴더 미리보기 아이콘 자리 수.
     * 순정은 가로 2칸 이상이면 무조건 3열이라 3×1·4×1 폴더에서 4번째 앱부터 마지막 자리에 묶임.
     * 순정 크기(1×1·1×2·2×1·2×2)는 그대로 두고, 새 크기만 칸당 1.5개 비율로 자리를 늘림.
     */
    private static int previewCols(int spanX, int spanY) {
        if (spanX <= 2 && spanY <= 2) return -1; // 순정 크기
        return spanX == 1 ? 1 : (int) Math.floor(spanX * 1.5f);
    }

    private static int previewRows(int spanX, int spanY) {
        if (spanX <= 2 && spanY <= 2) return -1;
        return spanY == 1 ? 1 : (int) Math.floor(spanY * 1.5f);
    }

    /** 새 크기 폴더의 미리보기 아이콘 하나의 위치 (순정 computePreviewItemDrawingParams 와 같은 식) */
    private static void placePreviewItem(Object rule, int index, Object params) {
        if (params == null || index < 0) return;
        Object info = XposedHelpers.getObjectField(rule, "mInfo");
        if (info == null || !(Boolean) XposedHelpers.callMethod(info, "hasExtendedGrids")) return;
        try {
            if ((Boolean) XposedHelpers.callMethod(info, "isCurrentDisplayHighLightGrid")) return;
        } catch (Throwable ignored) {
        }
        int sx = (Integer) XposedHelpers.callMethod(info, "getSpanX");
        int sy = (Integer) XposedHelpers.callMethod(info, "getSpanY");
        int cols = previewCols(sx, sy), rows = previewRows(sx, sy);
        if (cols <= 0 || rows <= 0 || index >= cols * rows) return;
        int row = index / cols, col = index % cols;
        if (XposedHelpers.getBooleanField(rule, "mIsRtl")) col = cols - 1 - col;
        float size = XposedHelpers.getFloatField(rule, "mBaselineIconSize");
        float gapX = XposedHelpers.getFloatField(rule, "mPreviewSubIconGapX");
        float gapY = XposedHelpers.getFloatField(rule, "mPreviewSubIconGapY");
        float x = col * (size + 2f * gapX) + XposedHelpers.getFloatField(rule, "mPreviewPaddingX") + gapX
                + XposedHelpers.getFloatField(rule, "mAnimOffsetX") + XposedHelpers.getIntField(rule, "mBasePreviewOffsetX");
        float y = row * (size + 2f * gapY) + XposedHelpers.getFloatField(rule, "mPreviewPaddingY") + gapY
                + XposedHelpers.getFloatField(rule, "mAnimOffsetY") + XposedHelpers.getIntField(rule, "mBasePreviewOffsetY");
        float scale = XposedHelpers.getFloatField(rule, "mBaselineIconScale");
        XposedHelpers.callMethod(params, "update", x, y, scale, index);
    }

    /** 새 크기 폴더의 미리보기 배치(아이콘 크기·여백·간격)를 다시 계산. */
    private static void relayoutPreview(Object rule) {
        Object info = XposedHelpers.getObjectField(rule, "mInfo");
        if (info == null || !(Boolean) XposedHelpers.callMethod(info, "hasExtendedGrids")) return;
        int sx = (Integer) XposedHelpers.callMethod(info, "getSpanX");
        int sy = (Integer) XposedHelpers.callMethod(info, "getSpanY");
        if (previewCols(sx, sy) <= 0) return;
        // 순정 getPreviewColumn 후킹은 최적화된 호출 경로에서 건너뛰어질 수 있어 직접 계산한 값을 씀
        int cols = previewCols(sx, sy);
        int rows = previewRows(sx, sy);
        if (cols <= 0 || rows <= 0) return;
        Object cfg = XposedHelpers.getObjectField(rule, "mSizeConfig");
        if (cfg == null) return;
        float availX = XposedHelpers.getIntField(rule, "mAvailableSpaceX");
        float availY = XposedHelpers.getIntField(rule, "mAvailableSpaceY");
        if (availX <= 0 || availY <= 0) return;

        // 폴더 크기마다 칸을 가로·세로로 고르게 나눠 폴더 전체를 채우고, 아이콘은 칸에 맞춰 크기를 정함
        float edge = 0.05f * Math.min(availX, availY);
        float pitchX = (availX - 2f * edge) / cols;
        float pitchY = (availY - 2f * edge) / rows;
        if (pitchX <= 0 || pitchY <= 0) return;
        float size = Math.min(pitchX, pitchY) * 0.8f;
        float gapX = (pitchX - size) / 2f, gapY = (pitchY - size) / 2f;
        float padX = edge, padY = edge;

        int bubble = (Integer) XposedHelpers.callMethod(cfg, "getBubbleIconSize");
        int stackPad = (Integer) XposedHelpers.callMethod(cfg, "getMStackedIconPadding");
        int wsIcon = (Integer) XposedHelpers.callMethod(cfg, "getMWorkspaceIconSize");
        float scale = bubble > 0 ? size / bubble : 1f;

        XposedHelpers.setFloatField(rule, "mBaselineIconSize", size);
        XposedHelpers.setFloatField(rule, "mBaselineIconScale", scale);
        XposedHelpers.setFloatField(rule, "mPreviewPaddingX", padX);
        XposedHelpers.setFloatField(rule, "mPreviewPaddingY", padY);
        XposedHelpers.setFloatField(rule, "mPreviewSubIconGapX", gapX);
        XposedHelpers.setFloatField(rule, "mPreviewSubIconGapY", gapY);
        float sub = size / 2f - 2f * stackPad;
        float real = sub / scale;
        XposedHelpers.setFloatField(rule, "mStackedBaselineSubIconSize", sub);
        XposedHelpers.setFloatField(rule, "mStackedBaselineSubIconRealSize", real);
        if (wsIcon > 0) XposedHelpers.setFloatField(rule, "mStackedBaselineSubIconScale", real / wsIcon);
        XposedHelpers.setFloatField(rule, "mStackedPreviewSubIconGap", (bubble - real * 2f) / 4f);
        logLimited("ffLayout" + sx + "x" + sy, 2, "free folder: layout " + sx + "x" + sy + " " + cols + "x" + rows
                + " avail=" + availX + "x" + availY + " size=" + size + " pad=" + padX + "," + padY);
    }

    private void hookFolderPreviewGrid(ClassLoader cl) {
        try {
            Class<?> folderInfo = XposedHelpers.findClass("com.android.launcher3.model.data.FolderInfo", cl);
            Class<?> sizeCfg = XposedHelpers.findClass("com.android.launcher3.folder.big.SizeSpacingConfig", cl);
            XC_MethodHook infoHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    int sx = (Integer) XposedHelpers.callMethod(param.thisObject, "getSpanX");
                    int sy = (Integer) XposedHelpers.callMethod(param.thisObject, "getSpanY");
                    boolean col = param.method.getName().endsWith("Column");
                    int v = col ? previewCols(sx, sy) : previewRows(sx, sy);
                    if (v > 0 && (Integer) param.getResult() != 2) param.setResult(v); // 2 = 4칸 격자 표시 모드는 순정 유지
                }
            };
            XposedHelpers.findAndHookMethod(folderInfo, "getPreviewColumn", infoHook);
            XposedHelpers.findAndHookMethod(folderInfo, "getPreviewRow", infoHook);

            XC_MethodHook spanHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if ((Boolean) param.args[2]) return; // 4칸 격자 표시 모드
                    int sx = (Integer) param.args[0], sy = (Integer) param.args[1];
                    boolean col = param.method.getName().contains("Column");
                    int v = col ? previewCols(sx, sy) : previewRows(sx, sy);
                    if (v > 0) param.setResult(v);
                }
            };
            XposedHelpers.findAndHookMethod(sizeCfg, "getItemColumnBySpan", int.class, int.class, boolean.class, spanHook);
            XposedHelpers.findAndHookMethod(sizeCfg, "getItemRowBySpan", int.class, int.class, boolean.class, spanHook);

            // 순정 아이콘 크기·여백 계산은 "가로로 긴 폴더 = 1줄"을 가정해서 새 크기(3×1·4×1·3×2 …)에서는
            // 겹치거나(3×2) 크기가 0 이하로 나와 아이콘이 사라짐. 순정 배치 규칙 init 이 끝난 뒤
            // 새 크기일 때만 정사각 칸을 열·행 수에 맞춰 가운데 정렬하도록 크기·여백·간격을 다시 넣음.
            Class<?> rule = XposedHelpers.findClassIfExists("com.android.launcher3.folder.OplusClippedFolderIconLayoutRule", cl);
            if (rule != null) {
                // 아이콘 위치도 직접 계산: 순정은 위치를 정할 때 getPreviewColumn 을 다시 부르는데,
                // 최적화된 경로에서는 후킹이 건너뛰어져 순정 3열로 줄바꿈되는 문제가 있었음
                XposedBridge.hookAllMethods(rule, "computePreviewItemDrawingParams", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            placePreviewItem(param.thisObject, (Integer) param.args[0], param.getResult());
                        } catch (Throwable t) {
                            logOnce("ffPlaceErr", "free folder: place failed " + t);
                        }
                    }
                });
                XposedBridge.hookAllMethods(rule, "init", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.args.length != 5) return;
                            relayoutPreview(param.thisObject);
                        } catch (Throwable t) {
                            logOnce("ffLayoutErr", "free folder: layout failed " + t);
                        }
                    }
                });
            }

            // 작은 함수라 호출부에 인라인돼 있을 수 있음 → 호출부 해제
            deopt(sizeCfg, "getContentPadding", "getContentPaddingFactor", "getContentPaddingFactorInGrid",
                    "getFactor", "getItemIconSize", "getPreviewIconSize", "getBigContainerRemoveIconScale");
            deopt(folderInfo, "getAllTypeMaxPreviewIconWithStacked", "getMaxPreviewChildWithStacked",
                    "getMaxPreviewIconWithStacked", "getMaxPreviewIconWithoutStacked");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.folder.OplusClippedFolderIconLayoutRule", cl),
                    "init", "computePreviewItemDrawingParams");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.folder.FolderGridOrganizer", cl), "calculateGridSize");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.folder.FolderIcon", cl), "updatePreviewWithTouch");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.folder.FlexibleFolderIcon", cl), "inFallenIconsRectArea");
            log("folder preview grid hook ok");
        } catch (Throwable t) {
            log("folder preview grid hook failed: " + t);
        }
    }

    /** 크기 애니메이션이 끝난 뒤(0.6초) 순정 크기 변경 처리(onItemSizeChanged)를 한 번 호출 */
    private static void rebuildPreviewLater(Object folderIcon) {
        android.view.View v = (android.view.View) folderIcon;
        v.postDelayed(() -> {
            try {
                XposedHelpers.callMethod(folderIcon, "onItemSizeChanged");
                v.invalidate();
                logLimited("ffRebuild", 5, "free folder: preview rebuilt");
            } catch (Throwable t) {
                logOnce("ffRebuildErr", "free folder: preview rebuild failed " + t);
            }
        }, 600);
    }

    /** CellLayout 의 칸 사이 간격 (없으면 0) */
    private static float borderSpace(Object layout, boolean x) {
        try {
            Object p = XposedHelpers.getObjectField(layout, "mBorderSpace");
            if (p instanceof android.graphics.Point) return x ? ((android.graphics.Point) p).x : ((android.graphics.Point) p).y;
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 원하는 칸 수에 가장 가까운 허용 크기 (화면 끝을 넘지 않는 것 중에서) */
    private static int[] nearestSpan(int wantX, int wantY, int maxX, int maxY) {
        int[] best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int[] s : Prefs.FREE_FOLDER_SPANS) {
            if (s[0] > maxX || s[1] > maxY) continue;
            int score = Math.abs(s[0] - wantX) * 10 + Math.abs(s[1] - wantY) * 11;
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    // ───────────── 애니메이션 ─────────────

    /** 등장 애니메이션 끄기: 런처가 확인하는 속성을 참으로 돌려줌 */
    private void hookUnlockAnim(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("android.os.SystemProperties", cl,
                    "getBoolean", String.class, boolean.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (PROP_DISABLE_UNLOCK.equals(param.args[0])) param.setResult(true);
                        }
                    });
            log("unlock anim hook ok");
        } catch (Throwable t) {
            log("unlock anim hook failed: " + t);
        }
    }

    /** 레이어 애니메이션 수정: 가장자리 확장 제외 앱 목록을 비움 */
    private void hookLayerFix(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(CLS_EXT_BLACKLIST, cl);
            Object list = XposedHelpers.getStaticObjectField(c, "PKG_ICON_DISABLE");
            if (list instanceof List) ((List<?>) list).clear();
            XposedHelpers.findAndHookMethod(c, "getPKG_ICON_DISABLE", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (r instanceof List) ((List<?>) r).clear();
                }
            });
            log("layer fix hook ok");
        } catch (Throwable t) {
            log("layer fix hook failed: " + t);
        }
    }

    /**
     * 앱 애니메이션 곡선: 창 열기/닫기는 스프링 채널 7개로 움직이고,
     * 채널마다 (응답 시간, 감쇠비) 를 설정하는 메서드가 있음 → 그 값을 프리셋에 맞게 바꿈.
     * 스프링 클래스 이름은 난독화돼 있어서 AppLaunchAnimRunner.getAnimation() 의 반환 타입으로 찾음.
     */
    private void hookAppCurve(ClassLoader cl, final int preset) {
        try {
            Class<?> runner = XposedHelpers.findClass(CLS_LAUNCH_RUNNER, cl);
            Class<?> springAnim = runner.getDeclaredMethod("getAnimation").getReturnType();
            Class<?> channel = XposedHelpers.findClass(CLS_SPRING_CHANNEL, cl);
            Method target = null;
            for (Method m : springAnim.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 3 && p[0] == channel && p[1] == float.class && p[2] == float.class
                        && m.getReturnType() == void.class) {
                    target = m;
                    break;
                }
            }
            if (target == null) throw new NoSuchMethodException("spring setter not found in " + springAnim.getName());
            XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    float response = (Float) param.args[1];
                    float damping = (Float) param.args[2];
                    boolean motion = damping < 1f; // 감쇠비 1 미만 = 위치/크기처럼 튕김이 있는 채널
                    switch (preset) {
                        case 1: // 부드럽게
                            response *= 1.25f;
                            if (motion) damping = Math.min(1f, damping + 0.05f);
                            break;
                        case 2: // 빠르게
                            response *= 0.78f;
                            break;
                        case 3: // 탄력 있게
                            if (motion) damping = Math.max(0.55f, damping * 0.8f);
                            response *= 1.05f;
                            break;
                        case 4: // 튀지 않게
                            if (motion) damping = 1f;
                            response *= 1.08f;
                            break;
                        default:
                            return;
                    }
                    param.args[1] = response;
                    param.args[2] = damping;
                }
            });
            log("app curve hook ok: " + springAnim.getName() + "." + target.getName() + " preset=" + preset);
        } catch (Throwable t) {
            log("app curve hook failed: " + t);
        }
    }

    // ───────────── 하단 바 ─────────────

    /** 하단 바 아이콘 최대 개수: 순정 판정값에 늘린 만큼 더함 (간편 모드 제외) */
    private void hookHotseatMax(ClassLoader cl, final int extra) {
        final int target = Prefs.HOTSEAT_DEFAULT + extra;
        // 하단 바 격자(CellLayout) 칸 수도 늘려야 6번째 이후 아이콘이 격자 안에 배치됨
        try {
            Class<?> idp = XposedHelpers.findClass("com.android.launcher3.OplusInvariantDeviceProfile", cl);
            XC_MethodHook grid = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object o = param.thisObject;
                    int cur = XposedHelpers.getIntField(o, "numShownHotseatIcons");
                    // 간편 모드(3~4칸)는 건드리지 않음
                    if (cur >= 5 && cur < target) {
                        XposedHelpers.setIntField(o, "numShownHotseatIcons", target);
                        try {
                            int rt = XposedHelpers.getIntField(o, "numRealTimeShownHotseatIcons");
                            if (rt >= 5 && rt < target) XposedHelpers.setIntField(o, "numRealTimeShownHotseatIcons", target);
                        } catch (Throwable ignored) {
                        }
                        logOnce("hotseatGrid", "hotseat grid " + cur + " -> " + target);
                    }
                }
            };
            XposedBridge.hookAllMethods(idp, "updateNumShownHotseatIcons", grid);
            XposedBridge.hookAllMethods(idp, "initGridExt", grid);
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.OplusHotseat", cl), "resetLayout");
        } catch (Throwable t) {
            log("hotseat grid hook failed: " + t);
        }
        try {
            Class<?> c = XposedHelpers.findClass(CLS_EXPAND_CONFIG, cl);
            XposedHelpers.findAndHookMethod(c, "getHotseatNormalItemsMaxCountBy",
                    boolean.class, boolean.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if ((Boolean) param.args[1]) return; // 간편 모드
                            param.setResult(Math.max(1, (Integer) param.getResult() + extra));
                        }
                    });
            // 판정 함수가 호출부에 인라인돼 있으면 후킹이 안 먹으므로 호출부를 해제
            deopt(c, "getHotseatNormalItemMaxCount");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.model.OplusLoaderCursor", cl), "checkItemPlacement");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.hotseat.HotseatSpringCenterLayoutViewModel", cl),
                    "handleHotseatItemDragIn", "onDrop", "performReorder");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.Workspace", cl), "onDrop");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher3.taskbar.OplusTaskbarModelCallbacks", cl), "commitItemsToUI");
            deopt(XposedHelpers.findClassIfExists("com.android.launcher.backup.util.BackupRestoreUtils", cl), "hotseatNormalNumOverItem");
            log("hotseat max hook ok, extra=" + extra);
        } catch (Throwable t) {
            log("hotseat max hook failed: " + t);
        }
    }

    // ───────────── 폴더 ─────────────

    /** 폴더 크기별 모서리: 배경 반지름(mRadius)이 정해진 직후 비율을 곱함 */
    private void hookFolderRadius(ClassLoader cl, final Map<String, Float> scale) {
        try {
            Class<?> c = XposedHelpers.findClass(CLS_PREVIEW_BG, cl);
            XposedBridge.hookAllMethods(c, "updateParamsBeforeSetup", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    int[] span = spanOf(param.args);
                    Float s = scale.get(span[0] + "x" + span[1]);
                    if (s == null) return;
                    Object o = param.thisObject;
                    float r = XposedHelpers.getFloatField(o, "mRadius");
                    // 이번 호출에서 mRadius 가 새로 계산되지 않았다면(지난번 결과 그대로) 원래 값으로 되돌려 중복 곱셈 방지
                    Object lastScaled = XposedHelpers.getAdditionalInstanceField(o, "lsScaled");
                    Object lastOrig = XposedHelpers.getAdditionalInstanceField(o, "lsOrig");
                    if (lastScaled instanceof Float && lastOrig instanceof Float && r == (Float) lastScaled) {
                        r = (Float) lastOrig;
                    }
                    float scaled = r * s;
                    XposedHelpers.setAdditionalInstanceField(o, "lsOrig", r);
                    XposedHelpers.setAdditionalInstanceField(o, "lsScaled", scaled);
                    XposedHelpers.setFloatField(o, "mRadius", scaled);
                    logOnce("folder" + span[0] + "x" + span[1], "folder " + span[0] + "x" + span[1] + " radius " + r + " -> " + scaled);
                }
            });
            // setup 이 끝난 뒤 배경 뷰(FolderRoundImageView)와 배경 드로어블(유리 효과)에 직접 반영
            XposedBridge.hookAllMethods(c, "setup", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args.length < 8) return; // 5인자 setup 은 8인자 setup 을 호출하므로 그쪽에서 처리
                    applyFolderRadius(param.thisObject);
                }
            });
            log("folder radius hook ok: " + scale);
        } catch (Throwable t) {
            log("folder radius hook failed: " + t);
        }
    }

    private static void applyFolderRadius(Object bg) {
        try {
            Object scaled = XposedHelpers.getAdditionalInstanceField(bg, "lsScaled");
            if (!(scaled instanceof Float)) return;
            float r = XposedHelpers.getFloatField(bg, "mRadius");
            Object view = XposedHelpers.getObjectField(bg, "mBgView");
            if (view != null) {
                XposedHelpers.callMethod(view, "setMRadius", r);
                ((android.view.View) view).invalidateOutline();
                ((android.view.View) view).invalidate();
            }
            Object d = XposedHelpers.getObjectField(bg, "mBgDrawable");
            if (d instanceof android.graphics.drawable.GradientDrawable) {
                // GlassDrawable 도 GradientDrawable 을 상속하며 setCornerRadius 를 재정의함
                ((android.graphics.drawable.GradientDrawable) d).setCornerRadius(r);
            } else if (d != null) {
                try {
                    XposedHelpers.callMethod(d, "setRadius", r);
                } catch (Throwable ignored) {
                }
            }
            logOnce("folderApply", "folder radius applied r=" + r);
        } catch (Throwable t) {
            logOnce("folderApplyErr", "folder radius apply failed: " + t);
        }
    }

    /** 폴더 아이콘 뷰의 ItemInfo(spanX/spanY)에서 크기를 얻음. 없으면 마지막 int[] 인자 사용 */
    private static int[] spanOf(Object[] args) {
        for (Object a : args) {
            if (a instanceof android.view.View) {
                Object tag = ((android.view.View) a).getTag();
                if (tag != null) {
                    try {
                        int x = XposedHelpers.getIntField(tag, "spanX");
                        int y = XposedHelpers.getIntField(tag, "spanY");
                        if (x > 0 && y > 0) return new int[]{x, y};
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        for (int i = args.length - 1; i >= 0; i--) {
            if (args[i] instanceof int[]) {
                int[] a = (int[]) args[i];
                if (a.length >= 2 && a[0] > 0 && a[1] > 0) return new int[]{a[0], a[1]};
            }
        }
        return new int[]{1, 1};
    }

    // ───────────── 공통 ─────────────

    /** LSPosed 의 XposedBridge.deoptimizeMethod 가 있으면 호출부를 인터프리터로 돌려 인라인을 풂 */
    private static void deopt(Class<?> c, String... names) {
        if (c == null) return;
        Method d;
        try {
            d = XposedBridge.class.getDeclaredMethod("deoptimizeMethod", Member.class);
        } catch (Throwable t) {
            return;
        }
        for (Method m : c.getDeclaredMethods()) {
            for (String n : names) {
                if (m.getName().equals(n)) {
                    try {
                        d.invoke(null, m);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static final java.util.Set<String> LOGGED = new java.util.HashSet<>();

    private static void logOnce(String key, String s) {
        synchronized (LOGGED) {
            if (!LOGGED.add(key)) return;
        }
        log(s);
    }

    private static final Map<String, Integer> LOG_COUNT = new HashMap<>();

    private static void logLimited(String key, int max, String s) {
        synchronized (LOG_COUNT) {
            int n = LOG_COUNT.getOrDefault(key, 0);
            if (n >= max) return;
            LOG_COUNT.put(key, n + 1);
        }
        log(s);
    }

    private static void log(String s) {
        XposedBridge.log(TAG + s);
    }
}
