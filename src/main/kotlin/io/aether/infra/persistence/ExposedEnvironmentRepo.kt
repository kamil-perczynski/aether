package io.aether.infra.persistence

import io.aether.domain.environment.Environment
import io.aether.domain.environment.EnvironmentRepo
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedEnvironmentRepo : EnvironmentRepo {

    override fun findAll(): List<Environment> {
        return EnvironmentsTable.selectAll()
            .orderBy(EnvironmentsTable.sortOrder, SortOrder.ASC)
            .map(::toEnvironment)
    }

    override fun find(name: String): Environment {
        return tryFind(name) ?: throw ResourceMissingException(Environment::class.java, name)
    }

    override fun tryFind(name: String): Environment? {
        return EnvironmentsTable.selectAll()
            .where { EnvironmentsTable.name eq name }
            .singleOrNull()
            ?.let(::toEnvironment)
    }

    private fun toEnvironment(row: ResultRow): Environment {
        return Environment(
            name = row[EnvironmentsTable.name],
            type = row[EnvironmentsTable.type],
            sortOrder = row[EnvironmentsTable.sortOrder],
        )
    }
}
