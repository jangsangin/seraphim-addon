package com.mi.onextbox.lsp.yuki

import android.util.Log
import com.highcapable.yukihookapi.YukiHookAPI
import com.highcapable.yukihookapi.hook.core.api.priority.YukiHookPriority
import com.highcapable.yukihookapi.hook.param.HookParam
import com.highcapable.yukihookapi.hook.param.PackageParam
import de.robv.android.xposed.XposedBridge
import java.lang.invoke.MethodHandles
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Hook engine of SeraphimBox, built on YukiHookAPI.
 *
 * Every hooked method gets exactly one YukiHookAPI hook (`member.hook { before { … } }`). The feature
 * hookers registered on that method form an ordered chain (highest priority first) that runs inside
 * the Yuki callback; the last [XposedInterface.Chain.proceed] calls the original method through
 * `invokeOriginal`, and its result or exception becomes the method's outcome.
 */
internal object YukiHookEngine : XposedInterface {
    private const val TAG = "SeraphimBox-Yuki"

    @Volatile
    private var packageParam: PackageParam? = null

    private val targets = ConcurrentHashMap<Executable, Target>()
    private val order = AtomicLong()

    /** Called from the Yuki entry with the first [PackageParam] of this process. */
    fun attach(param: PackageParam) {
        if (packageParam == null) packageParam = param
    }

    val attached: Boolean get() = packageParam != null

    override fun getFrameworkName(): String = runCatching { YukiHookAPI.Status.Executor.name }.getOrDefault("unknown")

    override fun getFrameworkVersion(): String =
        runCatching { YukiHookAPI.Status.Executor.versionName }.getOrDefault("unknown")

    override fun getApiVersion(): Int = runCatching { YukiHookAPI.Status.Executor.apiLevel }.getOrDefault(82)

    override fun log(priority: Int, tag: String?, msg: String) = log(priority, tag, msg, null)

    override fun log(priority: Int, tag: String?, msg: String, tr: Throwable?) {
        // XposedBridge.log is what LSPosed shows in its log screen; keep every line there.
        val level = when (priority) {
            Log.VERBOSE -> "V"; Log.DEBUG -> "D"; Log.WARN -> "W"; Log.ERROR, Log.ASSERT -> "E"; else -> "I"
        }
        XposedBridge.log("[$level] ${tag ?: TAG}: $msg")
        if (tr != null) XposedBridge.log(tr)
    }

    override fun hook(origin: Executable): XposedInterface.HookBuilder = Builder(origin)

    override fun deoptimize(executable: Executable): Boolean = Deoptimizer.deoptimize(executable)

    override fun getInvoker(method: Method): XposedInterface.Invoker<*, Method> = MethodInvoker(method)

    override fun <T> getInvoker(constructor: Constructor<T>): XposedInterface.CtorInvoker<T> = ConstructorInvoker(constructor)

    /** True when SeraphimBox owns a Yuki hook on [executable]. */
    fun isHooked(executable: Executable): Boolean = targets[executable]?.installed == true

    private class Builder(private val executable: Executable) : XposedInterface.HookBuilder {
        private var priority = XposedInterface.PRIORITY_DEFAULT
        private var mode = XposedInterface.ExceptionMode.PROTECTIVE
        private var id: String? = null

        override fun setPriority(priority: Int) = apply { this.priority = priority }
        override fun setExceptionMode(mode: XposedInterface.ExceptionMode) = apply { this.mode = mode }
        override fun setId(id: String?) = apply { this.id = id }
        override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle =
            install(executable, hooker, priority, mode, id)
    }

    private class Entry(
        @Volatile var hooker: XposedInterface.Hooker,
        val priority: Int,
        val mode: XposedInterface.ExceptionMode,
        val sequence: Long,
    )

    private class Target(val executable: Executable) {
        /** Copy-on-write, sorted by priority (high first), then by install order. */
        @Volatile var entries: Array<Entry> = emptyArray()
        @Volatile var installed = false
    }

    private fun install(
        executable: Executable,
        hooker: XposedInterface.Hooker,
        priority: Int,
        mode: XposedInterface.ExceptionMode,
        id: String?,
    ): XposedInterface.HookHandle {
        executable.isAccessible = true
        val target = targets.computeIfAbsent(executable, ::Target)
        val entry = Entry(hooker, priority, mode, order.incrementAndGet())
        synchronized(target) {
            if (!target.installed) {
                installYukiHook(target)
                target.installed = true
            }
            target.entries = (target.entries + entry)
                .sortedWith(compareByDescending<Entry> { it.priority }.thenBy { it.sequence })
                .toTypedArray()
        }
        return Handle(target, entry, id)
    }

    private fun installYukiHook(target: Target) {
        val param = checkNotNull(packageParam) { "YukiHookAPI has not loaded this process yet" }
        var failure: Throwable? = null
        with(param) {
            target.executable.hook(YukiHookPriority.DEFAULT) {
                before { dispatch(target, this) }
            }.onAllFailure { failure = it }
        }
        failure?.let { throw IllegalStateException("YukiHookAPI could not hook ${target.executable}", it) }
    }

    private class Handle(
        private val target: Target,
        private val entry: Entry,
        private val hookId: String?,
    ) : XposedInterface.HookHandle {
        override fun getExecutable(): Executable = target.executable
        override fun getId(): String? = hookId
        override fun unhook() {
            synchronized(target) { target.entries = target.entries.filterNot { it === entry }.toTypedArray() }
        }
        override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
            entry.hooker = hooker
            return this
        }
    }

    /** Yuki `before` callback: runs the whole chain and hands Yuki the final result or exception. */
    private fun dispatch(target: Target, param: HookParam) {
        val entries = target.entries
        if (entries.isEmpty()) return // No SeraphimBox hooker left: let the original run untouched.
        val chain = ChainImpl(target.executable, entries, 0, param.instanceOrNull, param.args.copyOf())
        try {
            param.result = chain.run()
        } catch (error: Throwable) {
            with(param) { error.throwToApp() }
        }
    }

    private class ChainImpl(
        private val executable: Executable,
        private val entries: Array<Entry>,
        private val index: Int,
        private val receiver: Any?,
        private val arguments: Array<Any?>,
    ) : XposedInterface.Chain {
        private var proceeded = false
        private var proceedResult: Any? = null
        /** The exception that came out of proceed(): it belongs to the call, not to this hooker. */
        private var downstreamError: Throwable? = null

        override fun getExecutable(): Executable = executable
        override fun getThisObject(): Any? = receiver
        override fun getArgs(): List<Any?> = arguments.asList()
        override fun getArg(index: Int): Any? = arguments[index]

        override fun proceed(): Any? = next(receiver, arguments)
        override fun proceed(args: Array<Any?>): Any? = next(receiver, args)
        override fun proceedWith(thisObject: Any): Any? = next(thisObject, arguments)
        override fun proceedWith(thisObject: Any, args: Array<Any?>): Any? = next(thisObject, args)

        /** Runs this link's hooker; a link past the end calls the original method. */
        fun run(): Any? {
            if (index >= entries.size) return original(executable, receiver, arguments)
            val entry = entries[index]
            return try {
                entry.hooker.intercept(this)
            } catch (error: Throwable) {
                if (error === downstreamError || entry.mode == XposedInterface.ExceptionMode.PASSTHROUGH) throw error
                // PROTECTIVE: the hooker failed by itself. Log it and finish the call as if it was not hooked.
                log(Log.ERROR, TAG, "Hooker failed on ${executable.declaringClass.name}#${executable.name}", error)
                downstreamError?.let { throw it }
                if (proceeded) proceedResult else next(receiver, arguments)
            }
        }

        private fun next(thisObject: Any?, args: Array<Any?>): Any? {
            proceeded = true
            downstreamError = null
            return try {
                ChainImpl(executable, entries, index + 1, thisObject, args.copyOf()).run().also { proceedResult = it }
            } catch (error: Throwable) {
                downstreamError = error
                throw error
            }
        }
    }

    /** Calls the original implementation, skipping every hook on [executable]. */
    fun original(executable: Executable, receiver: Any?, args: Array<Any?>): Any? = try {
        XposedBridge.invokeOriginalMethod(executable, receiver, args)
    } catch (error: InvocationTargetException) {
        throw error.targetException ?: error
    }

    private class MethodInvoker(private val method: Method) : XposedInterface.Invoker<MethodInvoker, Method> {
        private var origin = false

        init {
            method.isAccessible = true
        }

        override fun setType(type: XposedInterface.Invoker.Type): MethodInvoker = apply {
            origin = type === XposedInterface.Invoker.Type.ORIGIN
        }

        override fun invoke(thisObject: Any?, vararg args: Any?): Any? =
            if (origin) XposedBridge.invokeOriginalMethod(method, thisObject, args) else method.invoke(thisObject, *args)

        override fun invokeSpecial(thisObject: Any, vararg args: Any?): Any? {
            if (Modifier.isStatic(method.modifiers)) return invoke(null, *args)
            // A hooked method's backup is a direct (non-virtual) copy of this exact implementation.
            if (origin && isHooked(method)) return XposedBridge.invokeOriginalMethod(method, thisObject, args)
            val caller = Special.directSubclass(thisObject.javaClass, method.declaringClass)
                ?: return method.invoke(thisObject, *args) // Not overridden below the declaring class.
            return try {
                Special.lookup(caller).unreflectSpecial(method, caller).bindTo(thisObject).invokeWithArguments(*args)
            } catch (error: Throwable) {
                throw InvocationTargetException(error)
            }
        }
    }

    private class ConstructorInvoker<T>(private val constructor: Constructor<T>) : XposedInterface.CtorInvoker<T> {
        private var origin = false

        init {
            constructor.isAccessible = true
        }

        override fun setType(type: XposedInterface.Invoker.Type): XposedInterface.CtorInvoker<T> = apply {
            origin = type === XposedInterface.Invoker.Type.ORIGIN
        }

        override fun invoke(thisObject: Any?, vararg args: Any?): Any? =
            XposedBridge.invokeOriginalMethod(constructor, thisObject, args)

        override fun invokeSpecial(thisObject: Any, vararg args: Any?): Any? =
            XposedBridge.invokeOriginalMethod(constructor, thisObject, args)

        override fun newInstance(vararg args: Any?): T = constructor.newInstance(*args)

        override fun <U> newInstanceSpecial(subClass: Class<U>, vararg args: Any?): U {
            require(constructor.declaringClass.isAssignableFrom(subClass)) { "$subClass does not extend ${constructor.declaringClass}" }
            @Suppress("UNCHECKED_CAST")
            val instance = Special.allocate(subClass) as U
            XposedBridge.invokeOriginalMethod(constructor, instance, args)
            return instance
        }
    }

    /** Non-virtual calls and raw allocation for the invokers. */
    private object Special {
        private const val ALL_MODES = 15 // PUBLIC | PRIVATE | PROTECTED | PACKAGE

        /** The class right below [declaring] in [type]'s hierarchy, or null when [type] is [declaring]. */
        fun directSubclass(type: Class<*>, declaring: Class<*>): Class<*>? {
            var current: Class<*>? = type
            while (current != null && current.superclass != declaring) current = current.superclass
            return current
        }

        /**
         * A full-power lookup whose class is [caller]. ART dispatches an invoke-super handle to
         * caller.superclass's vtable entry, so a direct subclass of the declaring class gives exactly
         * the declaring class's implementation.
         */
        fun lookup(caller: Class<*>): MethodHandles.Lookup = runCatching {
            MethodHandles.Lookup::class.java.getDeclaredConstructor(Class::class.java, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(caller, ALL_MODES)
        }.getOrElse {
            HiddenApiBypass.newInstance(MethodHandles.Lookup::class.java, caller, ALL_MODES) as MethodHandles.Lookup
        }

        fun allocate(type: Class<*>): Any {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            return unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)!!
        }
    }

    /** LSPosed's deoptimizer, reached by name so the module also loads on frameworks without it. */
    private object Deoptimizer {
        private val legacy: Method? by lazy {
            runCatching { XposedBridge::class.java.getDeclaredMethod("deoptimizeMethod", java.lang.reflect.Member::class.java) }
                .getOrNull()?.apply { isAccessible = true }
        }
        private val native: Method? by lazy {
            runCatching {
                Class.forName("org.lsposed.lspd.nativebridge.HookBridge", false, XposedBridge::class.java.classLoader)
                    .getDeclaredMethod("deoptimizeMethod", Executable::class.java)
            }.getOrNull()?.apply { isAccessible = true }
        }

        fun deoptimize(executable: Executable): Boolean {
            native?.let { method ->
                runCatching { return method.invoke(null, executable) as? Boolean ?: true }
            }
            legacy?.let { method ->
                runCatching { method.invoke(null, executable); return true }
            }
            return false
        }
    }
}
