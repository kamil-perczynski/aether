package io.aether.domain.environment

interface EnvironmentRepo {
    fun findAll(): List<Environment>
    fun find(name: String): Environment
    fun tryFind(name: String): Environment?
    fun create(environment: Environment): Environment
    fun update(environment: Environment): Environment
    fun delete(environment: Environment)
}
