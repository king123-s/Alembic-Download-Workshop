package com.example.downloadmanager.domain.model

/** 下载任务优先级（非抢占式：仅影响空闲槽位释放时的调度顺序，不中断正在运行的任务） */
enum class TaskPriority {
    HIGH,
    NORMAL,
    LOW
}
