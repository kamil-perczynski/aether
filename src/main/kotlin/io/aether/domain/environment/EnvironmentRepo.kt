package io.aether.domain.environment

interface EnvironmentRepo {
    fun findAll(): List<Environment>
    fun find(name: String): Environment
    fun tryFind(name: String): Environment?
}
