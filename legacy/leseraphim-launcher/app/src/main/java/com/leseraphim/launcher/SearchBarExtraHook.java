package com.leseraphim.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 하단 검색창 부가 기능.
 * 1) 레이아웃 재배치 막기: 하단 검색창을 켜고 끌 때 순정이 띄우는 "홈 화면 배치 초기화" 경고와 아이콘 재배치를 막음.
 *    담당 클래스(BottomSearchCompat)는 버전마다 이름이 바뀜(17.5.4 vt0, 17.5.5 du0) → 실행 중에 구조로 찾음.
 * 2) 검색창 크기 보호: 순정이 위젯 내용을 살짝 줄여 그리는 것(child scale)을 하단 검색창에서만 막음.
 */
final class SearchBarExtraHook {
    private SearchBarExtraHook() {}

    private static final String TAG = "LeSeraphimLauncher: ";

    // ───────────── 1. 레이아웃 재배치 막기 ─────────────
    static void hookLayoutCompat(ClassLoader cl, String apkPath) {
        // 클래스 이름 목록을 훑어야 해서 런처 시작을 막지 않도록 백그라운드에서 찾음 (설정을 바꿀 때 쓰이므로 충분히 이름)
        new Thread(() -> {
            try {
                long t0 = System.currentTimeMillis();
                Class<?> compat = findCompat(cl, apkPath);
                if (compat == null) {
                    log("layout compat: class not found");
                    return;
                }
                install(compat, cl);
                log("layout compat hook ok: " + compat.getName() + " (" + (System.currentTimeMillis() - t0) + "ms)");
            } catch (Throwable t) {
                log("layout compat hook failed: " + t);
            }
        }, "LeSeraphimScan").start();
    }

    /** 이름 없는 BottomSearchCompat 를 메서드 모양으로 찾음 (클래스 초기화는 하지 않음) */
    @SuppressWarnings("deprecation")
    private static Class<?> findCompat(ClassLoader cl, String apkPath) throws Exception {
        Class<?> launcher = XposedHelpers.findClass("com.android.launcher3.Launcher", cl);
        dalvik.system.DexFile dex = new dalvik.system.DexFile(apkPath);
        try {
            for (Enumeration<String> e = dex.entries(); e.hasMoreElements(); ) {
                String name = e.nextElement();
                if (name.indexOf('.') >= 0 || name.length() > 4) continue; // 기본 패키지의 짧은 이름만
                Class<?> c;
                try {
                    c = Class.forName(name, false, cl);
                } catch (Throwable t) {
                    continue;
                }
                if (looksLikeCompat(c, launcher)) return c;
            }
        } finally {
            dex.close();
        }
        return null;
    }

    private static boolean looksLikeCompat(Class<?> c, Class<?> launcher) {
        try {
            boolean selfField = false;
            int atomicBools = 0;
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() == c) selfField = true;
                else if (f.getType() == AtomicBoolean.class) atomicBools++;
            }
            if (!selfField || atomicBools < 2) return false;
            boolean logTag = false, applyLayout = false, needAlert = false, setAlert = false, provider = false;
            for (Method m : c.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                boolean st = Modifier.isStatic(m.getModifiers());
                if ("getLogTag".equals(m.getName()) && p.length == 0 && m.getReturnType() == String.class) logTag = true;
                else if (!st && p.length == 1 && p[0] == launcher && m.getReturnType() == void.class) applyLayout = true;
                else if (st && p.length == 1 && p[0] == Context.class && m.getReturnType() == boolean.class) needAlert = true;
                else if (st && p.length == 2 && p[0] == Context.class && p[1] == boolean.class && m.getReturnType() == void.class) setAlert = true;
                else if (p.length == 1 && p[0] == ComponentName.class && m.getReturnType() == boolean.class) provider = true;
            }
            return logTag && applyLayout && needAlert && setAlert && provider;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void install(Class<?> compat, ClassLoader cl) {
        Class<?> launcher = XposedHelpers.findClass("com.android.launcher3.Launcher", cl);
        for (Method m : compat.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            boolean st = Modifier.isStatic(m.getModifiers());
            if (!st && p.length == 1 && p[0] == launcher && m.getReturnType() == void.class) {
                // 하단 검색창 유무에 맞춰 홈 화면 줄 수를 바꾸며 아이콘을 다시 배치하는 부분 → 하지 않음
                XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                    @Override
                    protected Object replaceHookedMethod(MethodHookParam param) {
                        log("layout compat: blocked layout reload " + m.getName());
                        return null;
                    }
                });
            } else if (st && "o".equals(m.getName()) && p.length == 1 && p[0] == Context.class
                    && m.getReturnType() == boolean.class) {
                // "배치 초기화" 경고가 필요한지 → 아니오
                // (같은 모양의 다른 메서드는 "하단 검색창 사용 중인지"라서 이름으로 구분 — 17.5.4·17.5.5 모두 o)
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(false));
            } else if (st && p.length == 2 && p[0] == Context.class && p[1] == boolean.class && m.getReturnType() == void.class) {
                // 경고 표시 예약 → 하지 않음
                XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING);
            }
        }
        // 이미 예약된 경고 표시 플래그 해제
        for (Field f : compat.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != AtomicBoolean.class) continue;
            if (!"r".equals(f.getName())) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof AtomicBoolean) ((AtomicBoolean) v).set(false);
            } catch (Throwable ignored) {
            }
        }
    }

    // ───────────── 2. 검색창 크기 보호 ─────────────
    static void hookKeepSize(ClassLoader cl) {
        try {
            Class<?> host = XposedHelpers.findClass("com.android.launcher3.widget.CustomLauncherAppWidgetHostView", cl);
            XposedHelpers.findAndHookMethod(host, "setChildScale", float.class, float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!isBottomBar((View) param.thisObject)) return;
                    if ((Float) param.args[0] == 1f && (Float) param.args[1] == 1f) return;
                    logOnceKeep("search bar: kept full size (stock scale " + param.args[0] + "x" + param.args[1] + ")");
                    param.args[0] = 1f;
                    param.args[1] = 1f;
                }
            });
            XposedHelpers.findAndHookMethod(host, "onLayout", boolean.class, int.class, int.class, int.class, int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            View v = (View) param.thisObject;
                            if (!isBottomBar(v)) return;
                            try {
                                XposedHelpers.setObjectField(v, "mChildScaleX", 1f);
                                XposedHelpers.setObjectField(v, "mChildScaleY", 1f);
                            } catch (Throwable ignored) {
                            }
                            if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
                                View child = ((ViewGroup) v).getChildAt(0);
                                if (child.getScaleX() != 1f || child.getScaleY() != 1f) {
                                    logOnceKeep("search bar: kept full size (child scale " + child.getScaleX() + ")");
                                    child.setScaleX(1f);
                                    child.setScaleY(1f);
                                }
                            }
                        }
                    });
            log("search bar keep size hook ok");
        } catch (Throwable t) {
            log("search bar keep size hook failed: " + t);
        }
    }

    /** 하단 검색창 컨테이너 안의 위젯인지 */
    private static boolean isBottomBar(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if (p.getClass().getName().endsWith("BottomSearchBoxContainerView")) return true;
        }
        return false;
    }

    private static boolean sKeepLogged;

    private static void logOnceKeep(String s) {
        if (sKeepLogged) return;
        sKeepLogged = true;
        log(s);
    }

    private static void log(String s) {
        XposedBridge.log(TAG + s);
    }
}
