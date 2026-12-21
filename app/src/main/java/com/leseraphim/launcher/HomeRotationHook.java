package com.leseraphim.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 홈 화면 회전.
 * 순정 런처(Launcher3 기반)는 이미 "pref_allowRotation" 값으로 홈 화면 회전을 처리함
 * (RotationHelper → 꺼져 있으면 세로 고정(5), 켜져 있으면 자동 회전 따름(-1), 최근 작업 화면도 같은 값을 들음).
 * 폰에서는 이 값을 바꾸는 화면만 없어서, 시스템 런처 설정(홈 화면 설정)에 스위치를 하나 추가하고
 * 그 스위치가 순정 값(com.android.launcher3.prefs / pref_allowRotation)을 바꾸게 함.
 * 설정 화면은 런처와 같은 프로세스라 순정 리스너가 바로 받아서 재시작 없이 적용됨.
 */
final class HomeRotationHook {
    private HomeRotationHook() {}

    private static final String TAG = "LeSeraphimLauncher: ";
    private static final String STOCK_PREFS = "com.android.launcher3.prefs";
    private static final String STOCK_KEY = "pref_allowRotation";
    private static final String OUR_KEY = "leseraphim_allow_home_rotation";
    private static final String CLS_SETTINGS_ACTIVITY = "com.android.launcher.settings.LauncherSettingsActivity";
    private static final String CLS_PREF_FRAGMENT = "androidx.preference.PreferenceFragment";
    private static final String CLS_PREF_FRAGMENT_COMPAT = "androidx.preference.PreferenceFragmentCompat";
    private static final String CLS_PREFERENCE = "androidx.preference.Preference";
    private static final String CLS_PREF_GROUP = "androidx.preference.PreferenceGroup";
    private static final String CLS_SWITCH = "com.coui.appcompat.preference.COUISwitchPreference";

    static void hook(ClassLoader cl) {
        try {
            Class<?> fragmentCls = findSettingsFragment(cl);
            if (fragmentCls == null) throw new ClassNotFoundException("launcher settings fragment");
            int n = 0;
            for (Method m : fragmentCls.getDeclaredMethods()) {
                if (!m.getName().equals("onCreatePreferences")) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            addSwitch(cl, param.thisObject);
                        } catch (Throwable t) {
                            log("home rotation: add switch failed " + t);
                        }
                    }
                });
                n++;
            }
            if (n == 0) throw new NoSuchMethodException(fragmentCls.getName() + ".onCreatePreferences");
            log("home rotation: settings hook ok (" + fragmentCls.getName() + ")");
        } catch (Throwable t) {
            log("home rotation: settings hook failed " + t);
        }
    }

    /** 설정 화면 액티비티가 들고 있는 프래그먼트 필드의 타입으로 찾음 (난독화 이름 대비), 없으면 17.6.3 이름. */
    private static Class<?> findSettingsFragment(ClassLoader cl) {
        Class<?> base = XposedHelpers.findClassIfExists(CLS_PREF_FRAGMENT, cl);
        if (base == null) base = XposedHelpers.findClassIfExists(CLS_PREF_FRAGMENT_COMPAT, cl);
        Class<?> act = XposedHelpers.findClassIfExists(CLS_SETTINGS_ACTIVITY, cl);
        if (act != null && base != null) {
            for (Field f : act.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (base.isAssignableFrom(t) && t != base) return t;
            }
        }
        Class<?> fallback = XposedHelpers.findClassIfExists("com.android.launcher.settings.c", cl);
        if (fallback != null && base != null && base.isAssignableFrom(fallback)) return fallback;
        return null;
    }

    private static void addSwitch(ClassLoader cl, Object fragment) throws Throwable {
        if (XposedHelpers.callMethod(fragment, "findPreference", (CharSequence) OUR_KEY) != null) return;
        Context ctx = (Context) XposedHelpers.callMethod(fragment, "getContext");
        if (ctx == null) return;

        Class<?> prefCls = XposedHelpers.findClass(CLS_PREFERENCE, cl);
        Class<?> groupCls = XposedHelpers.findClass(CLS_PREF_GROUP, cl);

        // 홈 화면 레이아웃 잠금과 같은 묶음에 넣음, 없으면 전체 화면 끝에
        Object group = XposedHelpers.callMethod(fragment, "findPreference", (CharSequence) "category_launcher_layout");
        if (group == null || !groupCls.isInstance(group)) {
            try {
                group = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
            } catch (Throwable t) {
                group = null;
            }
        }
        if (group == null) {
            log("home rotation: no preference group");
            return;
        }

        final SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(STOCK_PREFS, Context.MODE_PRIVATE);
        Object sw = XposedHelpers.findConstructorExact(CLS_SWITCH, cl, Context.class).newInstance(ctx);
        XposedHelpers.callMethod(sw, "setKey", OUR_KEY);
        XposedHelpers.callMethod(sw, "setPersistent", false);
        String[] text = texts();
        XposedHelpers.callMethod(sw, "setTitle", (CharSequence) text[0]);
        XposedHelpers.callMethod(sw, "setSummary", (CharSequence) text[1]);
        XposedHelpers.callMethod(sw, "setChecked", sp.getBoolean(STOCK_KEY, false));

        // 변경 리스너 인터페이스 이름은 난독화됨 → setOnPreferenceChangeListener 의 인자 타입으로 만듦
        Method setListener = findMethod(prefCls, "setOnPreferenceChangeListener");
        if (setListener == null) throw new NoSuchMethodException("setOnPreferenceChangeListener");
        Class<?> listenerType = setListener.getParameterTypes()[0];
        Object listener = Proxy.newProxyInstance(cl, new Class<?>[]{listenerType}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    default: return "HomeRotationListener";
                }
            }
            if (method.getReturnType() == boolean.class && args != null && args.length == 2) {
                boolean on = Boolean.TRUE.equals(args[1]);
                sp.edit().putBoolean(STOCK_KEY, on).apply();
                log("home rotation: " + STOCK_KEY + "=" + on);
                return true;
            }
            return null;
        });
        setListener.setAccessible(true);
        setListener.invoke(sw, listener);

        Method add = findAddPreference(groupCls, prefCls);
        if (add == null) throw new NoSuchMethodException("PreferenceGroup.addPreference");
        add.setAccessible(true);
        add.invoke(group, sw);
        log("home rotation: switch added, current=" + sp.getBoolean(STOCK_KEY, false));
    }

    /** addPreference 는 17.6.3 에서 이름이 g 로 바뀜. 이름이 있으면 그것, 없으면 Preference 하나를 받는 void 메서드. */
    private static Method findAddPreference(Class<?> groupCls, Class<?> prefCls) {
        Method fallback = null;
        for (Method m : groupCls.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 1 || p[0] != prefCls) continue;
            if (m.getName().equals("addPreference")) return m;
            if (m.getReturnType() == void.class && fallback == null) fallback = m;
        }
        return fallback;
    }

    private static Method findMethod(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterTypes().length == 1) return m;
            }
        }
        return null;
    }

    private static String[] texts() {
        String lang = Locale.getDefault().getLanguage();
        if ("ko".equals(lang)) return new String[]{"홈 화면 회전", "자동 회전이 켜져 있으면 홈 화면도 가로로 돌아갑니다"};
        if ("zh".equals(lang)) return new String[]{"主屏幕旋转", "开启自动旋转时，主屏幕也可横屏显示"};
        return new String[]{"Home screen rotation", "Rotate the home screen when auto-rotate is on"};
    }

    private static void log(String s) {
        XposedBridge.log(TAG + s);
    }
}
