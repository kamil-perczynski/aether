package io.aether.domain.task

interface TaskRepo {
    suspend fun findAll(): List<Task>
    suspend fun find(id: Long): Task?
    suspend fun create(task: TaskCreate): Task
}
