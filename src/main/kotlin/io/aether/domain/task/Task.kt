package io.aether.domain.task

import java.time.LocalDate
import java.time.OffsetDateTime

data class Task(
    val id: Long,
    val title: String,
    val description: String?,
    val dueDate: LocalDate?,
    val createdBy: String,
    val createdAt: OffsetDateTime,
)

data class TaskCreate(
    val title: String,
    val description: String?,
    val dueDate: LocalDate?,
    val createdBy: String,
)
