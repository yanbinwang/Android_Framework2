package com.example.framework.utils.builder

import android.os.CountDownTimer
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.ViewDataBinding
import androidx.fragment.app.Fragment
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.framework.utils.function.doOnDestroy
import com.example.framework.utils.function.value.secondsMs
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 定时器构建类
 */
class TimerBuilder(private val observer: LifecycleOwner) {
    private val timerMap by lazy { ConcurrentHashMap<String, Job>() }
    private val countDownMap by lazy { ConcurrentHashMap<String, CountDownTimer>() }

    companion object {
        // 默认计时器tag
        private const val TASK_DEFAULT_TAG = "TASK_DEFAULT"
        // 默认倒计时tag
        private const val COUNT_DOWN_DEFAULT_TAG = "COUNT_DOWN_DEFAULT"

        /**
         * @delayMillis：延时时间（单位：毫秒）
         */
        inline fun LifecycleCoroutineScope?.schedule(crossinline run: () -> Unit, delayMillis: Long = 1000L): Job? {
            this ?: return null
            return launch {
                delay(delayMillis)
                withContext(Main.immediate) {
                    run()
                }
            }
        }

        inline fun AppCompatActivity?.schedule(crossinline run: () -> Unit, delayMillis: Long = 1000L) = this?.lifecycleScope?.schedule(run, delayMillis)

        inline fun Fragment?.schedule(crossinline run: () -> Unit, delayMillis: Long = 1000L) = this?.lifecycleScope?.schedule(run, delayMillis)

        inline fun LifecycleOwner?.schedule(crossinline run: () -> Unit, delayMillis: Long = 1000L) = this?.lifecycleScope?.schedule(run, delayMillis)

        inline fun ViewDataBinding?.schedule(crossinline run: () -> Unit, delayMillis: Long = 1000L) = this?.lifecycleOwner?.lifecycleScope?.schedule(run, delayMillis)

        /**
         * 使用 GlobalScope 生命周期不可控，务必持有返回的 Job 并在合适时机 cancel
         * 优先使用 LifecycleOwner/Fragment/AppCompatActivity 等扩展版本
         */
        inline fun fireAndForgetSchedule(crossinline run: () -> Unit, delayMillis: Long = 1000L): Job {
            return GlobalScope.launch {
                delay(delayMillis)
                withContext(Main.immediate) {
                    run()
                }
            }
        }

        @Deprecated(message = "禁止在主线程使用！这会直接 ANR。如需延时请使用 lifecycleScope.launch { delay() }", level = DeprecationLevel.ERROR)
        inline fun blockingDelayThenRun(crossinline run: () -> Unit, delayMillis: Long = 1000L) {
            runBlocking {
                delay(delayMillis)
                withContext(Main.immediate) {
                    run()
                }
            }
        }
    }

    init {
        // 销毁所有定时器
        observer.doOnDestroy {
            timerMap.values.forEach {
                it.cancel()
            }
            countDownMap.values.forEach {
                it.cancel()
            }
            timerMap.clear()
            countDownMap.clear()
        }
    }

    /**
     * 计时(累加)-开始
     *
     * @delayMillis（延迟时间）
     * 作用：表示任务首次执行前需要等待的时间（单位：毫秒）
     * 任务将在调用 schedule() 方法后延迟 2 秒（2000ms）执行第一次
     * timer.schedule(task, 2000, 3000);
     *
     * @periodMillis（周期时间）
     * 作用：表示任务每次执行完成后，下一次执行的间隔时间（单位：毫秒）
     * 任务首次执行延迟 2 秒，之后每隔 3 秒重复执行一次
     * timer.schedule(task, 2000, 3000);
     */
    fun startTask(tag: String = TASK_DEFAULT_TAG, run: (() -> Unit), delayMillis: Long = 0L, periodMillis: Long = 1000L) {
        // 先停止旧的任务
        stopTask(tag)
        if (timerMap[tag] == null) {
            val job = observer.lifecycleScope.launch {
                delay(delayMillis)
                flow {
                    while (true) {
                        emit(Unit)
                        delay(periodMillis)
                    }
                }.flowOn(IO).collect {
                    withContext(Main.immediate) {
                        run()
                    }
                }
            }
            timerMap[tag] = job
        }
    }

    /**
     * 计时（累加）-结束
     */
    fun stopTask(tag: String = TASK_DEFAULT_TAG) {
        timerMap.remove(tag)?.cancel()
    }

    fun stopTask(vararg tags: String) {
        tags.forEach {
            stopTask(it)
        }
    }

    /**
     * 倒计时-开始
     * millisInFuture：-》总时长/总周期时间
     * 从调用start（）到倒计时结束并调用onFinish（）的未来毫秒数（单位：毫秒）
     *
     * countDownInterval:-》间隔时间
     * 接收onTick（长）回调的时间间隔（单位：毫秒）
     */
    fun startCountDown(tag: String = COUNT_DOWN_DEFAULT_TAG, onTick: ((second: Long) -> Unit), onFinish: (() -> Unit), millisInFuture: Long = 1.secondsMs, countDownInterval: Long = 1000L) {
        stopCountDown(tag)
        if (countDownMap[tag] == null) {
            countDownMap[tag] = object : CountDownTimer(millisInFuture, countDownInterval) {
                override fun onTick(millisUntilFinished: Long) {
                    onTick.invoke((millisUntilFinished / 1000L))
                }

                override fun onFinish() {
                    stopCountDown(tag)
                    onFinish.invoke()
                }
            }
            countDownMap[tag]?.start()
        }
    }

    /**
     * 倒计时-结束
     */
    fun stopCountDown(tag: String = COUNT_DOWN_DEFAULT_TAG) {
        countDownMap.remove(tag)?.cancel()
    }

    fun stopCountDown(vararg tags: String) {
        tags.forEach {
            stopCountDown(it)
        }
    }

}