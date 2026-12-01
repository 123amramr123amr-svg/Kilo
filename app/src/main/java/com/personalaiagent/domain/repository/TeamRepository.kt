package com.personalaiagent.domain.repository

import com.personalaiagent.domain.model.TeamRole
import kotlinx.coroutines.flow.Flow

/**
 * The team of agents and their endpoints.
 *
 * Keys are never part of [TeamRole]: they go through [CredentialStore] under
 * `team:<id>`, so the database file never contains a secret.
 */
interface TeamRepository {

    fun observeRoles(): Flow<List<TeamRole>>

    /** Every role, in order, ready or not. */
    suspend fun roles(): List<TeamRole>

    /** Enabled roles that have an endpoint, a model and a key — in order. */
    suspend fun activeRoles(): List<TeamRole>

    suspend fun role(id: String): TeamRole?

    /** Saves the role; [apiKey] replaces the stored key only when not blank. */
    suspend fun save(role: TeamRole, apiKey: String? = null)

    suspend fun delete(id: String)

    suspend fun setEnabled(id: String, enabled: Boolean)

    /** Moves a role one place earlier or later in the pipeline. */
    suspend fun move(id: String, up: Boolean)

    /** Inserts the four default roles once, on a fresh install. */
    suspend fun ensureSeeded()

    suspend fun readKey(id: String): String?

    /** Removes every role and every role key. Part of "delete all my data". */
    suspend fun clearAll()
}
