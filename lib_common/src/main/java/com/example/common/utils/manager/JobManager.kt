package com.example.common.utils.manager

import androidx.lifecycle.LifecycleOwner
import com.example.framework.utils.function.doOnDestroy
import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap

/**
 * 管理对应页面所有的job对象
 * val key = object {}.javaClass.enclosingMethod?.name ?: "unknown"
 */
class JobManager(observer: LifecycleOwner) {
    // 用于存储协程 Job 的线程安全集合
    private val jobMap by lazy { ConcurrentHashMap<String, Job>() }

    init {
        observer.doOnDestroy {
            destroy()
        }
    }

    /**
     * 管理协程 Job 的方法
     * key: String = getCallerMethodName()
     */
    fun manageJob(job: Job, key: String) {
        // 如果之前的 Job 存在，取消并从集合中移除
        jobMap[key]?.let {
            it.cancel()
            jobMap.remove(key)
        }
        // 新的 Job 添加到集合中
        jobMap[key] = job
    }

    /**
     * 释放/清除所有 Job
     */
    fun destroy() {
        jobMap.values.forEach { it.cancel() }
        jobMap.clear()
    }

}