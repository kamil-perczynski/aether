package io.aether.controllers

import io.aether.api.dto.TaskCreateDto
import io.aether.api.dto.TaskDto
import io.aether.domain.task.Task
import io.aether.domain.task.TaskCreate
import io.aether.domain.task.TaskRepo
import io.aether.infra.auth.JwtAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class TaskController(
    private val taskRepo: TaskRepo,
    private val jsonBinder: JsonBinder,
    private val authScheme: JwtAuthScheme,
    private val permissionChecker: PermissionChecker,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            get("/api/tasks") {
                permissionChecker.checkPermission(call.principal, TASK_READ)
                call.respond(taskRepo.findAll().map { it.toDto() })
            }

            get("/api/tasks/{id}") {
                permissionChecker.checkPermission(call.principal, TASK_READ)
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: throw IllegalArgumentException("Invalid task id")
                // Thrown here, not in the repo: the @Timed proxy wraps exceptions thrown from suspend methods
                val task = taskRepo.find(id) ?: throw ResourceMissingException(Task::class.java, id)
                call.respond(task.toDto())
            }

            post("/api/tasks") {
                permissionChecker.checkPermission(call.principal, TASK_WRITE)
                val request = jsonBinder.bindBody<TaskCreateDto>(call, ApiValidator::validateTaskCreate)
                val task = taskRepo.create(
                    TaskCreate(
                        title = request.title,
                        description = request.description,
                        dueDate = request.dueDate,
                        createdBy = call.principal.id,
                    )
                )
                call.respond(HttpStatusCode.Created, task.toDto())
            }
        }
    }
}

private fun Task.toDto() = TaskDto(
    id = id,
    title = title,
    description = description,
    dueDate = dueDate,
    createdBy = createdBy,
    createdAt = createdAt,
)
