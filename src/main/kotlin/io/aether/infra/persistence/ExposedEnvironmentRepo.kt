package io.aether.infra.persistence

import io.aether.domain.environment.Environment
import io.aether.domain.environment.EnvironmentRepo
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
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

    override fun create(environment: Environment): Environment {
        EnvironmentsTable.insert {
            it[name] = environment.name
            it[type] = environment.type
            it[sortOrder] = environment.sortOrder
        }
        return find(environment.name)
    }

    override fun update(environment: Environment): Environment {
        EnvironmentsTable.update({ EnvironmentsTable.name eq environment.name }) {
            it[type] = environment.type
            it[sortOrder] = environment.sortOrder
        }
        return find(environment.name)
    }

    override fun delete(environment: Environment) {
        EnvironmentsTable.deleteWhere { EnvironmentsTable.name eq environment.name }
    }

    private fun toEnvironment(row: ResultRow): Environment {
        return Environment(
            name = row[EnvironmentsTable.name],
            type = row[EnvironmentsTable.type],
            sortOrder = row[EnvironmentsTable.sortOrder],
        )
    }
}
