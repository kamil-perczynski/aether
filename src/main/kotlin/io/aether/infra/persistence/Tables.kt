package io.aether.infra.persistence

import io.aether.domain.feature.Constraint
import io.aether.domain.feature.Variant
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.json.jsonb
import tools.jackson.module.kotlin.readValue

object EnvironmentsTable : Table("environments") {
    val name = varchar("name", 100)
    val type = varchar("type", 50)
    val sortOrder = integer("sort_order")

    override val primaryKey = PrimaryKey(name)
}

object FeaturesTable : Table("features") {
    val name = varchar("name", 100)
    val project = varchar("project", 100)
    val description = varchar("description", 1000).nullable()
    val type = varchar("type", 50)
    val stale = bool("stale")
    val impressionData = bool("impression_data")
    val createdAt = timestampWithTimeZone("created_at")
    val lastModifiedAt = timestampWithTimeZone("last_modified_at")

    override val primaryKey = PrimaryKey(name)
}

object FeatureEnvironmentsTable : Table("feature_environments") {
    val featureName = varchar("feature_name", 100).references(FeaturesTable.name, onDelete = ReferenceOption.CASCADE)
    val environment = varchar("environment", 100).references(EnvironmentsTable.name, onDelete = ReferenceOption.CASCADE)
    val enabled = bool("enabled")
    val variants = jsonb<List<Variant>>(
        "variants",
        { exposedJsonMapper.writeValueAsString(it) },
        { exposedJsonMapper.readValue(it) }
    )

    override val primaryKey = PrimaryKey(featureName, environment)
}

object FeatureStrategiesTable : Table("feature_strategies") {
    val id = javaUUID("id")
    val featureName = varchar("feature_name", 100).references(FeaturesTable.name, onDelete = ReferenceOption.CASCADE)
    val environment = varchar("environment", 100).references(EnvironmentsTable.name, onDelete = ReferenceOption.CASCADE)
    val name = varchar("name", 100)
    val title = varchar("title", 200).nullable()
    val parameters = jsonb<Map<String, String>>(
        "parameters",
        { exposedJsonMapper.writeValueAsString(it) },
        { exposedJsonMapper.readValue(it) }
    )
    val constraints = jsonb<List<Constraint>>(
        "constraints",
        { exposedJsonMapper.writeValueAsString(it) },
        { exposedJsonMapper.readValue(it) }
    )
    val variants = jsonb<List<Variant>>(
        "variants",
        { exposedJsonMapper.writeValueAsString(it) },
        { exposedJsonMapper.readValue(it) }
    )
    val sortOrder = integer("sort_order")
    val disabled = bool("disabled")

    override val primaryKey = PrimaryKey(id)
}

object ApiTokensTable : Table("api_tokens") {
    val id = long("id").autoIncrement()
    val name = varchar("name", 100)
    val type = varchar("type", 20)
    val environment = varchar("environment", 100)
    val secret = varchar("secret", 200)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
