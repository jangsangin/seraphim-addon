package com.leseraphim.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;

import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 하단 검색창(Google 검색 위젯) 관련 기능.
 *
 * 1) 길게 눌러 나오는 메뉴: Google 검색창일 때 브라우저 설정으로 가는 "검색 설정"은 숨기고
 *    "모양 사용자 지정"만 남겨 Google 검색 위젯 꾸미기 화면을 엶.
 * 2) 열기/닫기 애니메이션: 순정은 하단 검색창에서 연 화면을 닫을 때 일부러 대상 뷰를 비워
 *    ("bottom search QSB lightweight close") 그냥 사라지게 함. Google 화면을 닫을 때(뒤로 가기·홈 제스처)
 *    하단 검색창을 대상으로 돌려주고, 홈 제스처에서 위젯 대상을 버리는 판정을 꺼서
 *    앱 창이 검색창 모양으로 줄어들며 들어가게 함.
 */
final class SearchBarHook {
    private SearchBarHook() {}

    private static final String TAG = "LeSeraphimLauncher: ";
    private static final String GOOGLE_PKG = "com.google.android.googlequicksearchbox";
    private static final String CLS_CONTAINER = "com.android.launcher.bottomsearch.BottomSearchBoxContainerView";
    private static final String CLS_SHORTCUT = "com.android.launcher3.popup.OplusBaseSystemShortcut$";

    // ───────────── 1. 길게 누르기 메뉴 ─────────────
    /**
     * Google 검색창일 때: "검색 설정"(브라우저 설정)은 숨기고 "모양 사용자 지정"만 남김.
     * "모양 사용자 지정"은 Google 검색 위젯 꾸미기 화면을 엶 (열 수 없으면 순정 그대로).
     */
    static void hookMenu(ClassLoader cl) {
        try {
            Class<?> setting = XposedHelpers.findClass(CLS_SHORTCUT + "CustomizeSearchBoxAppearanceSetting", cl);
            XposedHelpers.findAndHookMethod(setting, "isEnabled", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(param.getResult()) && isGoogleItem(param.thisObject)) {
                        param.setResult(false);
                        logLimited("menuHide", "search bar: hid search settings item for Google widget");
                    }
                }
            });
            Class<?> appearance = XposedHelpers.findClass(CLS_SHORTCUT + "CustomizeSearchBoxAppearance", cl);
            XposedHelpers.findAndHookMethod(appearance, "onClick", View.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!isGoogleItem(param.thisObject)) return;
                        Object target = XposedHelpers.getObjectField(param.thisObject, "mTarget");
                        Object info = XposedHelpers.getObjectField(param.thisObject, "mItemInfo");
                        if (!(target instanceof Activity)) return;
                        if (!openCustomize((Activity) target, XposedHelpers.getIntField(info, "appWidgetId"))) return;
                        try {
                            XposedHelpers.callStaticMethod(XposedHelpers.findClass(
                                    "com.android.launcher3.popup.PopupMenuManager", cl), "closeOpenContainerCompat");
                        } catch (Throwable ignored) {
                        }
                        param.setResult(null);
                    } catch (Throwable t) {
                        log("search bar: appearance click failed " + t);
                    }
                }
            });
            log("search bar menu hook ok");
        } catch (Throwable t) {
            log("search bar menu hook failed: " + t);
        }
    }

    private static boolean isGoogleItem(Object shortcut) {
        try {
            Object info = XposedHelpers.getObjectField(shortcut, "mItemInfo");
            ComponentName cn = info == null ? null : (ComponentName) XposedHelpers.callMethod(info, "getTargetComponent");
            return cn != null && GOOGLE_PKG.equals(cn.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Google 검색 위젯의 꾸미기(위젯 설정) 화면 — 순정 해외판 설정 화면과 같은 방식 */
    private static boolean openCustomize(Activity launcher, int id) {
        if (id == -1) return false;
        try {
            AppWidgetProviderInfo pi = AppWidgetManager.getInstance(launcher).getAppWidgetInfo(id);
            log("search bar: widget " + id + " configure=" + (pi == null ? "no info" : pi.configure));
            if (pi == null || pi.configure == null) return false;
            AppWidgetHost host = (AppWidgetHost) XposedHelpers.callMethod(launcher, "getAppWidgetHost");
            host.startAppWidgetConfigureActivityForResult(launcher, id, Intent.FLAG_ACTIVITY_NEW_TASK, 13, (Bundle) null);
            log("search bar: opened Google customize");
            return true;
        } catch (Throwable t) {
            log("search bar: Google customize failed " + t);
            return false;
        }
    }

    // ───────────── 2. 열기/닫기 애니메이션 ─────────────
    private static volatile WeakReference<View> sContainer = new WeakReference<>(null);

    static void hookAnimation(ClassLoader cl) {
        // 하단 검색창 컨테이너 기억
        try {
            XC_MethodHook remember = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sContainer = new WeakReference<>((View) param.thisObject);
                }
            };
            XposedBridge.hookAllConstructors(XposedHelpers.findClass(CLS_CONTAINER, cl), remember);
            XposedBridge.hookAllMethods(XposedHelpers.findClass(CLS_CONTAINER, cl), "setSearchBoxWidgetView", remember);
        } catch (Throwable t) {
            log("search bar anim: container hook failed " + t);
            return;
        }

        // 뒤로 가기로 닫을 때 (패키지 이름으로 찾음)
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.android.launcher.Launcher", cl),
                    "getFirstMatchForAppClose", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.getResult() != null) return;
                            for (Object a : param.args) {
                                if (GOOGLE_PKG.equals(a)) {
                                    View v = barView();
                                    if (v != null) {
                                        param.setResult(v);
                                        int[] loc = new int[2];
                                        v.getLocationOnScreen(loc);
                                        logLimited("closeMatch", "search bar anim: close -> search bar " + v.getClass().getSimpleName()
                                                + " at " + loc[0] + "," + loc[1] + " " + v.getWidth() + "x" + v.getHeight());
                                    } else {
                                        logLimited("closeNoBar", "search bar anim: close for Google but search bar view unavailable");
                                    }
                                    return;
                                }
                            }
                        }
                    });
        } catch (Throwable t) {
            log("search bar anim: close match hook failed " + t);
        }

        // 닫기 애니메이션 대상 (실행 중인 작업 정보로 찾음)
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.android.launcher3.QuickstepTransitionManager", cl),
                    "findLauncherView", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.args.length == 0 || !isGoogleTarget(param.args[0])) return;
                            logLimited("lvSeen", "search bar anim: findLauncherView(Google) stock=" + param.getResult());
                            if (param.getResult() != null) return;
                            View v = barView();
                            if (v != null) {
                                param.setResult(v);
                                logLimited("launcherView", "search bar anim: launcher view -> search bar");
                            }
                        }
                    });
        } catch (Throwable t) {
            log("search bar anim: findLauncherView hook failed " + t);
        }

        // 뒤로 가기로 닫을 때: 순정은 여러 조건으로 "간단한 닫기"(위아래로만 접히는 기본 애니메이션)를 고름 →
        // 닫을 대상이 하단 검색창이면 간단한 닫기를 쓰지 않게 해서 검색창으로 줄어들며 들어가게 함
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.android.launcher3.QuickstepTransitionManager", cl),
                    "shouldUseLightCloseAnimation", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.args.length == 0 || !(param.args[0] instanceof View)) return;
                            View bar = barView();
                            if (bar == null || param.args[0] != bar) return;
                            logLimited("lite", "search bar anim: light close was " + param.getResult());
                            if (Boolean.TRUE.equals(param.getResult())) param.setResult(false);
                        }
                    });
        } catch (Throwable t) {
            log("search bar anim: light close hook failed " + t);
        }

        // 홈 제스처로 닫을 때: 순정은 닫을 대상 위젯이 "불규칙 위젯"이거나 "매끄럽지 않은 애니메이션" 위젯이면
        // 대상 뷰를 버리고 기본 애니메이션으로 바꿈 → 하단 검색창 위젯에서만 두 판정을 끔
        XC_MethodHook notForBar = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject != barView()) return;
                logLimited("flagSeen" + param.method.getName(), "search bar anim: " + param.method.getName()
                        + " was " + param.getResult());
                if (Boolean.TRUE.equals(param.getResult())) param.setResult(false);
            }
        };
        try {
            XposedHelpers.findAndHookMethod("com.android.launcher3.widget.LauncherAppWidgetHostView", cl,
                    "isIrregularWidget", notForBar);
        } catch (Throwable t) {
            log("search bar anim: isIrregularWidget hook failed " + t);
        }
        try {
            XposedHelpers.findAndHookMethod("com.android.launcher3.widget.CustomLauncherAppWidgetHostView", cl,
                    "isNonSeamlessAnimation", notForBar);
        } catch (Throwable t) {
            log("search bar anim: isNonSeamlessAnimation hook failed " + t);
        }
        log("search bar animation hook ok");
    }

    /** 화면에 보이는 하단 Google 검색창 위젯 뷰 */
    private static View barView() {
        View c = sContainer.get();
        if (c == null || !c.isAttachedToWindow() || !c.isShown()) return null;
        try {
            Object v = XposedHelpers.callMethod(c, "getSearchBoxWidgetView");
            if (v instanceof android.appwidget.AppWidgetHostView) {
                AppWidgetProviderInfo pi = ((android.appwidget.AppWidgetHostView) v).getAppWidgetInfo();
                if (pi != null && pi.provider != null && !GOOGLE_PKG.equals(pi.provider.getPackageName())) return null;
                View view = (View) v;
                return view.getWidth() > 0 && view.getHeight() > 0 ? view : null;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 닫히는 창(하나 또는 배열)이 Google 앱인지 — 작업 정보(RunningTaskInfo) 필드를 찾아 확인 */
    private static boolean isGoogleTarget(Object t) {
        if (t == null) return false;
        if (t.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(t); i++) if (isGoogleTarget(Array.get(t, i))) return true;
            return false;
        }
        if (t instanceof Collection) {
            for (Object o : (Collection<?>) t) if (isGoogleTarget(o)) return true;
            return false;
        }
        for (Class<?> c = t.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != ActivityManager.RunningTaskInfo.class) continue;
                try {
                    f.setAccessible(true);
                    ActivityManager.RunningTaskInfo ti = (ActivityManager.RunningTaskInfo) f.get(t);
                    if (ti == null) continue;
                    for (ComponentName cn : new ComponentName[]{ti.baseActivity, ti.topActivity}) {
                        if (cn != null && GOOGLE_PKG.equals(cn.getPackageName())) return true;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    private static final java.util.Map<String, Integer> sLogCount = new java.util.HashMap<>();

    private static void logLimited(String key, String s) {
        synchronized (sLogCount) {
            int n = sLogCount.getOrDefault(key, 0);
            if (n >= 3) return;
            sLogCount.put(key, n + 1);
        }
        log(s);
    }

    private static void log(String s) {
        XposedBridge.log(TAG + s);
    }
}
