package io.aether.infra.persistence

import io.aether.domain.task.Task
import io.aether.domain.task.TaskCreate
import io.aether.domain.task.TaskRepo
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.koin.core.annotation.Singleton

object TasksTable : Table("tasks") {
    val id = long("id").autoIncrement()
    val title = varchar("title", 200)
    val description = varchar("description", 2000).nullable()
    val dueDate = date("due_date").nullable()
    val createdBy = varchar("created_by", 100)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}

@Singleton
@Timed
class ExposedTaskRepo(private val database: Database) : TaskRepo {

    override suspend fun findAll(): List<Task> = suspendTransaction(database) {
        TasksTable.selectAll()
            .orderBy(TasksTable.id, SortOrder.DESC)
            .map(::toTask)
    }

    override suspend fun find(id: Long): Task? = suspendTransaction(database) {
        TasksTable.selectAll()
            .where { TasksTable.id eq id }
            .singleOrNull()
            ?.let(::toTask)
    }

    override suspend fun create(task: TaskCreate): Task = suspendTransaction(database) {
        val row = TasksTable.insert {
            it[title] = task.title
            it[description] = task.description
            it[dueDate] = task.dueDate
            it[createdBy] = task.createdBy
        }
        Task(
            id = row[TasksTable.id],
            title = row[TasksTable.title],
            description = row[TasksTable.description],
            dueDate = row[TasksTable.dueDate],
            createdBy = row[TasksTable.createdBy],
            createdAt = row[TasksTable.createdAt],
        )
    }

    private fun toTask(row: ResultRow) = Task(
        id = row[TasksTable.id],
        title = row[TasksTable.title],
        description = row[TasksTable.description],
        dueDate = row[TasksTable.dueDate],
        createdBy = row[TasksTable.createdBy],
        createdAt = row[TasksTable.createdAt],
    )
}
