package io.aether.infra.persistence

import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/** Serializes the JSONB columns: strategy parameters, constraints and variants. */
val exposedJsonMapper: JsonMapper = JsonMapper.builder()
    .addModule(KotlinModule.Builder().build())
    .build()
