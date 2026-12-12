package com.personalaiagent.di

import com.personalaiagent.data.repository.ChatRepositoryImpl
import com.personalaiagent.data.repository.ModelRepositoryImpl
import com.personalaiagent.data.repository.ProviderRepositoryImpl
import com.personalaiagent.data.repository.TaskRepositoryImpl
import com.personalaiagent.data.repository.TeamRepositoryImpl
import com.personalaiagent.data.remote.RemoteImageGeneration
import com.personalaiagent.data.workspace.SafWorkspaceRepository
import com.personalaiagent.domain.usecase.agent.AssetSkillLibrary
import com.personalaiagent.domain.usecase.agent.CheckpointStore
import com.personalaiagent.domain.usecase.agent.FileCheckpointStore
import com.personalaiagent.domain.usecase.agent.SkillSource
import com.personalaiagent.platform.AndroidDeviceControl
import com.personalaiagent.platform.AndroidShellRunner
import com.personalaiagent.platform.ShellExecutor
import com.personalaiagent.domain.repository.DeviceControl
import com.personalaiagent.domain.repository.ImageGeneration
import com.personalaiagent.domain.repository.ChatRepository
import com.personalaiagent.domain.repository.ModelRepository
import com.personalaiagent.domain.repository.ProviderRepository
import com.personalaiagent.domain.repository.TaskRepository
import com.personalaiagent.domain.repository.TeamRepository
import com.personalaiagent.domain.repository.WorkspaceRepository
import dagger.Binds
import dagger.Provides
import dagger.Module
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindPromptRepository(impl: com.personalaiagent.data.repository.PromptRepositoryImpl):
        com.personalaiagent.domain.repository.PromptRepository

    @Binds
    @Singleton
    abstract fun bindScheduleRepository(impl: com.personalaiagent.data.repository.ScheduleRepositoryImpl):
        com.personalaiagent.domain.repository.ScheduleRepository

    @Binds
    @Singleton
    abstract fun bindProviderRepository(impl: ProviderRepositoryImpl): ProviderRepository

    @Binds
    @Singleton
    abstract fun bindModelRepository(impl: ModelRepositoryImpl): ModelRepository

    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatRepository

    @Binds
    @Singleton
    abstract fun bindTaskRepository(impl: TaskRepositoryImpl): TaskRepository

    @Binds
    @Singleton
    abstract fun bindTeamRepository(impl: TeamRepositoryImpl): TeamRepository

    @Binds
    @Singleton
    abstract fun bindWorkspaceRepository(impl: SafWorkspaceRepository): WorkspaceRepository

    @Binds
    @Singleton
    abstract fun bindDeviceControl(impl: AndroidDeviceControl): DeviceControl

    @Binds
    @Singleton
    abstract fun bindImageGeneration(impl: RemoteImageGeneration): ImageGeneration

    @Binds
    @Singleton
    abstract fun bindSkillSource(impl: AssetSkillLibrary): SkillSource

    @Binds
    @Singleton
    abstract fun bindShellExecutor(impl: AndroidShellRunner): ShellExecutor

    companion object {

        /**
         * The undo log lives in the app's private storage, so its file is built
         * here and the store itself stays a plain class the JVM tests can create.
         */
        @Provides
        @Singleton
        fun provideCheckpointStore(
            @ApplicationContext context: android.content.Context,
            json: kotlinx.serialization.json.Json,
            time: com.personalaiagent.core.TimeProvider,
            ids: com.personalaiagent.core.IdGenerator,
            workspace: com.personalaiagent.domain.repository.WorkspaceRepository,
        ): CheckpointStore = FileCheckpointStore(
            file = java.io.File(context.filesDir, "checkpoints.json"),
            json = json,
            time = time,
            ids = ids,
            workspace = workspace,
        )
    }
}
