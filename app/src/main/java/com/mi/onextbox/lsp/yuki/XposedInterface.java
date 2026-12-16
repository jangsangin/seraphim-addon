package com.mi.onextbox.lsp.yuki;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * SeraphimBox's hook contract. It keeps the interceptor-chain shape the feature hookers were written
 * against (Hooker / Chain / HookHandle), but every hook is installed through YukiHookAPI
 * ({@link YukiHookEngine}); nothing here depends on libxposed.
 */
public interface XposedInterface {
    int PRIORITY_DEFAULT = 50;
    int PRIORITY_LOWEST = Integer.MIN_VALUE;
    int PRIORITY_HIGHEST = Integer.MAX_VALUE;

    /** Calls a method or constructor outside the normal virtual dispatch. */
    interface Invoker<T extends Invoker<T, U>, U extends Executable> {
        /** ORIGIN skips every hook on the target; CHAIN calls through the hooks. */
        final class Type {
            public static final Type ORIGIN = new Type(true);
            public static final Type CHAIN = new Type(false);
            final boolean origin;

            private Type(boolean origin) {
                this.origin = origin;
            }
        }

        T setType(Type type);

        Object invoke(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException;

        /** Non-virtual call: runs exactly this implementation even when {@code thisObject} overrides it. */
        Object invokeSpecial(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException;
    }

    interface CtorInvoker<T> extends Invoker<CtorInvoker<T>, Constructor<T>> {
        T newInstance(Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException, InstantiationException;

        /** Allocates {@code subClass} but runs only this constructor on it. */
        <U> U newInstanceSpecial(Class<U> subClass, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException, InstantiationException;
    }

    /** One call of a hooked method as it passes through the hookers, highest priority first. */
    interface Chain {
        Executable getExecutable();

        Object getThisObject();

        List<Object> getArgs();

        Object getArg(int index) throws IndexOutOfBoundsException;

        /** Runs the next hooker, or the original method after the last one. */
        Object proceed() throws Throwable;

        Object proceed(Object[] args) throws Throwable;

        Object proceedWith(Object thisObject) throws Throwable;

        Object proceedWith(Object thisObject, Object[] args) throws Throwable;
    }

    interface Hooker {
        Object intercept(Chain chain) throws Throwable;
    }

    interface HookHandle {
        Executable getExecutable();

        void unhook();

        String getId();

        /** Swaps the callback in place, keeping its position in the chain. */
        HookHandle replaceHook(Hooker hooker);
    }

    enum ExceptionMode {
        DEFAULT,
        /** A hooker that throws is logged and the call continues as if it had not been hooked. */
        PROTECTIVE,
        PASSTHROUGH,
    }

    interface HookBuilder {
        HookBuilder setPriority(int priority);

        HookBuilder setExceptionMode(ExceptionMode mode);

        HookBuilder setId(String id);

        HookHandle intercept(Hooker hooker);
    }

    default int getApiVersion() {
        return 82;
    }

    String getFrameworkName();

    String getFrameworkVersion();

    HookBuilder hook(Executable origin);

    boolean deoptimize(Executable executable);

    Invoker<?, Method> getInvoker(Method method);

    <T> CtorInvoker<T> getInvoker(Constructor<T> constructor);

    void log(int priority, String tag, String msg);

    void log(int priority, String tag, String msg, Throwable tr);
}
